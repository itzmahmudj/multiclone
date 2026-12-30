@file:Suppress("DEPRECATION")
package com.multiclone.app.data

import android.app.usage.StorageStatsManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.documentfile.provider.DocumentFile
import com.multiclone.app.R
import com.multiclone.app.domain.*
import java.io.*
import java.security.MessageDigest
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.zip.ZipFile
import org.json.JSONObject

data class Volume(val cache: Long?, val data: Long?, val supported: Boolean)
data class Backup(val id: String, val uri: Uri, val path: String, val digest: String,
                  val length: Long, val manifest: String) {
    private val info = JSONObject(manifest)
    val title = info.getString("appName")
    val original = info.getString("sourcePackage")
    val identity = info.getString("identity")
    val created = info.getLong("created")
    val size = info.getLong("size")
    fun matches(c: Clone) = c.installed && original == c.original && c.identity.isNotEmpty() && identity == c.identity
    fun json() = JSONObject().put("uri", uri).put("path", path).put("digest", digest)
        .put("length", length).put("manifest", manifest).toString()
    companion object {
        fun read(id: String, saved: String) = JSONObject(saved).run {
            Backup(id, Uri.parse(getString("uri")), getString("path"), getString("digest"),
                getLong("length"), getString("manifest"))
        }
    }
}

internal fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
private fun sha() = MessageDigest.getInstance("SHA-256")

class CacheStore(private val ctx: Context, private val catalog: LocalCatalog) {
    private val resolver = ctx.contentResolver
    private val pm = ctx.packageManager
    private val index = ctx.getSharedPreferences("backups", 0)

    fun list(): List<Backup> = index.all.mapNotNull { (key, value) ->
        runCatching { Backup.read(key, value as String) }.getOrNull()
    }.sortedByDescending { it.created }

    fun delete(b: Backup) {
        check(index.getString(b.id, null) == b.json())
        val ok = if (android.provider.DocumentsContract.isDocumentUri(ctx, b.uri))
            android.provider.DocumentsContract.deleteDocument(resolver, b.uri)
        else resolver.delete(b.uri, null, null) == 1
        if (!ok) throw Issue(R.string.not_deleted)
        check(index.edit().remove(b.id).commit())
    }

    private fun endpoint(c: Clone): Uri {
        require(c.installed && c.identity.isNotBlank())
        val authority = "${c.pkg}.mc_cache"
        val provider = requireNotNull(pm.resolveContentProvider(authority, 0))
        require(provider.packageName == c.pkg && provider.exported &&
            provider.readPermission == PERMISSION && provider.writePermission == PERMISSION)
        val local = requireNotNull(pm.getPackageArchiveInfo(catalog.files(c).first().path, PackageManager.GET_SIGNATURES))
        val current = pm.getPackageInfo(c.pkg, PackageManager.GET_SIGNATURES)
        require(local.packageName == c.pkg && local.versionCode == current.versionCode &&
            local.signatures?.singleOrNull() != null && local.signatures!!.contentEquals(current.signatures))
        return Uri.parse("content://$authority")
    }

    private fun call(c: Clone, method: String, args: Bundle? = null): Bundle {
        val result = resolver.call(endpoint(c), method, null, args)
        if (result == null || !result.getBoolean("ok")) throw Issue(R.string.cache_unavailable)
        return result
    }

    fun stats(c: Clone): Volume {
        if (!c.installed) return Volume(null, null, false)
        runCatching {
            val r = call(c, "stats")
            require(r.containsKey("cache") && r.containsKey("data"))
            return Volume(r.getLong("cache"), r.getLong("data"), true)
        }
        // Optional aggregate usage access never grants access to the underlying files.
        return runCatching {
            val info = pm.getApplicationInfo(c.pkg, 0)
            val manager = requireNotNull(ctx.getSystemService(StorageStatsManager::class.java))
            val stats = manager.queryStatsForPackage(info.storageUuid, c.pkg, android.os.Process.myUserHandle())
            Volume(stats.cacheBytes, (stats.dataBytes - stats.cacheBytes).coerceAtLeast(0), false)
        }.getOrDefault(Volume(null, null, false))
    }

    fun clear(c: Clone) { call(c, "clear") }

    private fun transfer(c: Clone, stage: File, write: Boolean, meta: String, size: Long, progress: (Float) -> Unit) {
        val mode = if (write) ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_TRUNCATE
            else ParcelFileDescriptor.MODE_READ_ONLY
        ParcelFileDescriptor.open(stage, mode).use { fd ->
            val args = Bundle().apply {
                putParcelable("stream", fd)
                putString("manifest", meta)
                putLong("size", size)
                putParcelable("progress", object : ResultReceiver(null) {
                    override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                        progress(resultCode.coerceIn(0, 100) / 100f)
                    }
                })
            }
            call(c, if (write) "pack" else "restore", args)
        }
    }

    private fun temporary(block: (File) -> Unit) {
        val tmp = File.createTempFile("mc-cache-", ".tmp", ctx.cacheDir)
        try { block(tmp) } finally { tmp.delete() }
    }

    // Hash the bytes at each boundary, including the final read from the document provider.
    private fun copy(input: InputStream, output: OutputStream?, limit: Long, progress: (Float) -> Unit): String {
        val hash = sha()
        val buffer = ByteArray(128 * 1024)
        var copied = 0L
        input.use {
            while (true) {
                val n = it.read(buffer)
                if (n < 0) break
                copied += n
                check(copied <= limit)
                hash.update(buffer, 0, n)
                output?.write(buffer, 0, n)
                progress(copied.toFloat() / limit.coerceAtLeast(1))
            }
        }
        check(copied == limit)
        return hash.digest().hex()
    }

    @RequiresApi(29)
    private fun media(name: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.RELATIVE_PATH, DEFAULT_FOLDER)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        return requireNotNull(resolver.insert(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values))
    }

    private fun create(folder: String?, name: String): Uri {
        if (folder == null) {
            if (Build.VERSION.SDK_INT < 29) throw Issue(R.string.folder_needed)
            return media(name)
        }
        val tree = DocumentFile.fromTreeUri(ctx, Uri.parse(folder))
        return tree?.createFile("application/zip", name)?.uri ?: throw Issue(R.string.folder_failed)
    }

    fun save(c: Clone, folder: String?, progress: (Float) -> Unit): Backup {
        val volume = stats(c)
        require(volume.supported)
        val size = requireNotNull(volume.cache)
        val now = Instant.now()
        val date = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS").withZone(ZoneId.systemDefault()).format(now)
        val file = "MultiClone_${c.original}_${c.number}_$date.zip"
        val manifest = JSONObject().put("format", 1).put("appName", c.title).put("package", c.pkg)
            .put("sourcePackage", c.original).put("index", c.number).put("identity", c.identity)
            .put("created", now.toEpochMilli()).put("date", now.toString()).put("size", size).toString()
        var saved: Backup? = null
        temporary { stage ->
            transfer(c, stage, true, manifest, size) { progress(it * .60f) }
            val len = stage.length()
            require(len > 0)
            verifyZip(stage, manifest, size)
            val uri = create(folder, file)
            try {
                val hash = requireNotNull(resolver.openOutputStream(uri, "wt")).use { out ->
                    copy(stage.inputStream(), out, len) { progress(.60f + .2f * it) }
                }
                check(copy(requireNotNull(resolver.openInputStream(uri)), null, len) { progress(.80f + .19f * it) } == hash)
                if (folder == null && Build.VERSION.SDK_INT >= 29) {
                    val published = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    check(resolver.update(uri, published, null, null) == 1)
                }
                val name = DocumentFile.fromSingleUri(ctx, uri)?.name ?: file
                val backup = Backup(UUID.randomUUID().toString(), uri, "${folderName(folder)}/$name", hash, len, manifest)
                check(index.edit().putString(backup.id, backup.json()).commit())
                saved = backup
                progress(1f)
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        }
        return requireNotNull(saved)
    }

    fun restore(c: Clone, backup: Backup, progress: (Float) -> Unit) {
        require(backup.matches(c) && index.getString(backup.id, null) == backup.json())
        temporary { stage ->
            val digest = stage.outputStream().use { out ->
                copy(requireNotNull(resolver.openInputStream(backup.uri)), out, backup.length) { progress(.4f * it) }
            }
            check(digest == backup.digest)
            verifyZip(stage, backup.manifest, backup.size)
            transfer(c, stage, false, backup.manifest, backup.size) { progress(.4f + it * .6f) }
        }
    }

    private fun verifyZip(file: File, manifest: String, size: Long) {
        ZipFile(file).use { zip ->
            val entries = zip.entries().asSequence().iterator()
            val m = entries.next()
            require(m.name == "manifest.json" && m.size == manifest.toByteArray().size.toLong())
            zip.getInputStream(m).use {
                val bytes = ByteArray(m.size.toInt())
                DataInputStream(it).readFully(bytes)
                require(it.read() == -1 && bytes.contentEquals(manifest.toByteArray()))
            }
            var sum = 0L
            val names = mutableSetOf<String>()
            for (entry in entries) {
                require(entry.name.startsWith("cache/") || entry.name.startsWith("code_cache/"))
                require(entry.name.split('/').none { it.isBlank() || it == "." || it == ".." || '\\' in it })
                require(names.add(entry.name) && names.size <= 100000 && entry.size in 0..(size - sum))
                sum += entry.size
            }
            require(sum == size)
        }
    }

    companion object {
        const val DEFAULT_FOLDER = "Documents/MultiClone/CacheBackups"
        const val PERMISSION = "com.multiclone.app.permission.CACHE"
        fun folderName(folder: String?) = if (folder == null) DEFAULT_FOLDER else
            runCatching { android.provider.DocumentsContract.getTreeDocumentId(Uri.parse(folder)).replace(':', '/') }.getOrDefault(folder)
    }
}
