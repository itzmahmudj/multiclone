@file:Suppress("DEPRECATION")
package com.multiclone.app.data

import com.multiclone.app.R
import com.multiclone.app.updates.*
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import com.multiclone.app.domain.*
import com.multiclone.app.engine.BuildRequest
import com.multiclone.app.engine.Repackager
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

class LocalCatalog(private val ctx: Context) : Catalog {
    private val pm = ctx.packageManager
    private val counters = ctx.getSharedPreferences("numbers", Context.MODE_PRIVATE)
    private val root = File(ctx.filesDir, "clones")
    private val prefix = "com.multiclone.inst_"

    private fun ApplicationInfo.files() = listOf(File(sourceDir)) + splitSourceDirs.orEmpty().map { File(it) }
    private fun folder(pkg: String): File {
        require(pkg.startsWith(prefix) && pkg.removePrefix(prefix).matches(Regex("[a-f0-9]{32}")))
        return File(root, pkg)
    }

    fun cleanAbandoned() {
        val expired = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        File(ctx.filesDir,"icon_drafts").listFiles().orEmpty()
            .filter { it.isFile && it.lastModified() < expired }.forEach { it.delete() }
        ctx.cacheDir.listFiles().orEmpty().filter {
            it.name.startsWith("mc-cache-") && it.name.endsWith(".tmp")
        }.forEach { it.delete() }
        root.listFiles().orEmpty().filter { it.name.startsWith(".building-") }.forEach {
            runCatching { Keys.delete(ctx, it.name.removePrefix(".building-")) }
            it.deleteRecursively()
        }
    }

    override fun scan(system: Boolean): List<SourceApp> {
        val packages = pm.getInstalledPackages(0)
        // Some ROMs return only our own package when denied. Check before filtering
        // out system apps so an empty user profile still counts as a valid scan.
        if (packages.none { it.packageName != ctx.packageName }) throw SecurityException()
        return packages.mapNotNull { info ->
            val app = info.applicationInfo ?: return@mapNotNull null
            val isSystem = app.flags and ApplicationInfo.FLAG_SYSTEM != 0
            if (info.packageName == ctx.packageName || (!system && isSystem)) return@mapNotNull null
            val files = app.files()
            val name = runCatching { app.loadLabel(pm).toString().trim() }.getOrNull()
            SourceApp(info.packageName, name?.takeIf { it.isNotBlank() } ?: info.packageName,
                info.versionName ?: info.versionCode.toString(), files.sumOf { it.length() },
                files.size, isSystem, info.lastUpdateTime)
        }.sortedBy { it.name.lowercase() }
    }

    fun installed(pkg: String) = try {
        pm.getPackageInfo(pkg, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) { false }

    override fun clones(): List<Clone> =
        root.listFiles().orEmpty().filter { it.name.startsWith(prefix) }.mapNotNull { dir ->
            runCatching {
                val json = JSONObject(File(folder(dir.name), "info.json").readText())
                Clone(dir.name, json.getString("original"), json.getString("title"),
                    json.getLong("number"), json.getLong("bytes"), json.getInt("parts"),
                    installed(dir.name), json.getLong("created"), json.optString("identity"), Revision.read(json))
            }.getOrNull()
        }.sortedByDescending { it.created }

    override fun next(app: SourceApp) = counters.getLong(app.pkg, 0L) + 1

    override suspend fun create(draft: Draft, number: Long, progress: (Phase) -> Unit): Clone {
        val coroutine = currentCoroutineContext()
        val source = draft.app.pkg
        val info = pm.signed(source)
        val stamp = info.stamp()
        val identity = "${stamp.code}:${stamp.certificate}"
        if (info.lastUpdateTime != draft.app.updated) throw Issue(R.string.updated)
        val app = requireNotNull(info.applicationInfo)
        val parts = app.files()
        if (!parts.all { it.isFile && it.canRead() }) throw Issue(R.string.read_apk)
        val pkg = prefix + UUID.randomUUID().toString().replace("-", "")
        val tmp = File(root, ".building-$pkg")
        if (!tmp.mkdirs()) throw Issue(R.string.io_error)
        var published = false
        try {
            val bytes = parts.sumOf { it.length() }
            val storage = requireNotNull(ctx.getSystemService(android.os.storage.StorageManager::class.java))
            val available = runCatching { storage.getAllocatableBytes(storage.getUuidForPath(tmp)) }
                .getOrElse { tmp.usableSpace }
            if (available <= 2 * bytes + 8L * 1024 * 1024) throw Issue(R.string.build_space)
            val title = draft.label(number)
            val key = if (draft.separateKey) pkg else "mc_shared"
            val signing = Keys.load(ctx, key, create = true)
            val photo = draft.photo?.let { File(it) }
            photo?.checkedCopy(File(tmp,"photo.png"))
            val resources = pm.getResourcesForApplication(app)
            val resolver: (Int) -> String? = { id -> runCatching { resources.getString(id) }.getOrNull() }
            val request = BuildRequest(source, pkg, title, parts, tmp, {
                val image = if (photo == null) Artwork.foreground(
                    Artwork.source(ctx, source, 384, draft.app.updated), draft.look, number)
                    else Photos.render(photo, draft.look, number)
                Artwork.png(image)
            }, { signing.signer() }, resolver)
            val result = Repackager { coroutine.ensureActive() }.build(request, progress)
            coroutine.ensureActive()
            if (pm.getPackageInfo(source, 0).lastUpdateTime != draft.app.updated) {
                throw Issue(R.string.updated)
            }
            val created = System.currentTimeMillis()
            val total = result.sumOf { it.length() }
            val json = JSONObject().put("original", source).put("identity", identity).put("title", title).put("created", created)
                .put("number", number).put("parts", result.size).put("bytes", total)
            val revision = stamp.record(source, pkg, title, signing.digest, draft.look, draft.separateKey, photo != null, result)
            File(tmp, "info.json").durable(revision.put(json).toString().toByteArray())
            ctx.bindIcon(pkg, tmp)
            if (!tmp.renameTo(folder(pkg))) throw Issue(R.string.io_error)
            published = true
            if (!counters.edit().putLong(source, number).commit()) throw Issue(R.string.io_error)
            return Clone(pkg, source, title, number, total, result.size, false, created, identity, revision)
        } finally {
            if (!published) {
                tmp.deleteRecursively()
                File(ctx.filesDir,"clone_icons/$pkg.png").delete()
                if (draft.separateKey) runCatching { Keys.delete(ctx, pkg) }
            }
        }
    }

    fun files(clone: Clone) = List(clone.parts) { i ->
        File(folder(clone.pkg), if (i == 0) "base.apk" else "split_$i.apk").also {
            if (!it.isFile || it.length() == 0L) throw Issue(R.string.io_error)
        }
    }

    fun export(clone: Clone, uri: Uri) {
        val files = files(clone)
        val stream = ctx.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
        stream.buffered().use { out ->
            if (files.size == 1) files.single().inputStream().use { it.copyTo(out) }
            else ZipOutputStream(out).use { zip ->
                zip.setLevel(0)
                for (file in files) {
                    zip.putNextEntry(ZipEntry(file.name))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    override fun forget(clone: Clone) {
        if (installed(clone.pkg)) throw Issue(R.string.first_remove)
        if (!folder(clone.pkg).deleteRecursively()) throw Issue(R.string.io_error)
        File(ctx.filesDir, "clone_icons/${clone.pkg}.png").delete()
        Artwork.invalidate(clone.pkg)
        Keys.delete(ctx, clone.pkg)
    }
}
