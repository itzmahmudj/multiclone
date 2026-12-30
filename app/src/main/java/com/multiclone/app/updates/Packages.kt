@file:Suppress("DEPRECATION")
package com.multiclone.app.updates

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.multiclone.app.R
import com.multiclone.app.data.*
import com.multiclone.app.domain.*
import com.multiclone.app.engine.Identity
import com.multiclone.app.engine.Manifest
import org.json.JSONObject
import java.io.*
import java.security.MessageDigest
import java.util.zip.ZipFile

internal fun File.digest(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().buffered(131072).use { stream ->
        val buffer = ByteArray(131072)
        while (true) {
            val n = stream.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().hex()
}

internal fun File.durable(data: ByteArray) {
    parentFile?.mkdirs()
    outputStream().use { out -> out.write(data); out.fd.sync() }
}

internal fun File.checkedCopy(other: File) {
    other.parentFile?.mkdirs()
    inputStream().use { input -> other.outputStream().use { out ->
        input.copyTo(out, 131072)
        out.fd.sync()
    } }
    check(other.length() == length() && digest() == other.digest())
}

internal fun PackageInfo.code() = PackageInfoCompat.getLongVersionCode(this)
internal fun PackageInfo.parts(): List<File> = requireNotNull(applicationInfo).let { app ->
    listOf(File(app.sourceDir)) + app.splitSourceDirs.orEmpty().sorted().map(::File)
}
internal fun PackageInfo.signer(): String {
    val signers = if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else signatures
    return signers.orEmpty().map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).hex() }
        .sorted().joinToString(",").ifBlank { throw Issue(R.string.signer_missing) }
}

internal val signingFlags get() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
    else PackageManager.GET_SIGNATURES

internal fun PackageManager.signed(pkg: String): PackageInfo = getPackageInfo(pkg, signingFlags)
internal fun PackageInfo.stamp(): SourceVersion {
    val files = parts()
    return SourceVersion(code(), versionName ?: code().toString(), lastUpdateTime, files.first().digest(),
        files.drop(1).map { it.digest() }.sorted(), files.sumOf { it.length() }, signer())
}

internal fun File.apks(): List<File> = listOf(resolve("base.apk")) +
    listFiles().orEmpty().filter { it.name.matches(Regex("split_[0-9]+[.]apk")) }.sortedBy { it.name }
internal fun List<File>.hashes() = map { it.digest() }.sorted()
internal fun File.json() = JSONObject(resolve("info.json").readText())

internal fun inspectContract(apks: List<File>, translate: Identity? = null): Pair<List<String>,List<String>> {
    val manifests = apks.map { apk ->
        ZipFile(apk).use { z ->
            val entry = z.getEntry("AndroidManifest.xml") ?: throw Issue(R.string.bad_manifest)
            if (entry.size !in 1..8388608L) throw Issue(R.string.big)
            val bytes = ByteArray(entry.size.toInt())
            DataInputStream(z.getInputStream(entry)).use { it.readFully(bytes) }
            Manifest(bytes)
        }
    }
    val who = translate?.copy(permissions = manifests.flatMap { it.permissions }.toSet())
    val pairs = manifests.mapIndexed { i, m ->
        if (who == null) m.contract() else Manifest(m.patch(who, i == 0)).contract()
    }
    return pairs.flatMap { it.first }.sorted() to pairs.flatMap { it.second }.sorted()
}

internal fun SourceVersion.record(source: String, target: String, name: String, cert: String, look: Look,
                                  separate: Boolean, photo: Boolean, built: List<File>): Revision {
    val (authorities, permissions) = inspectContract(built)
    return Revision(source, target, code, this.name, System.currentTimeMillis(), timestamp, base, splits,
        cert, certificate, PatchConfig(name, if (photo) "clone_icons/$target.png" else null,
            look, separate, authorities, permissions))
}

internal fun Context.bindIcon(target: String, folder: File) {
    val destination = File(filesDir, "clone_icons/$target.png")
    if (folder.resolve("photo.png").isFile) {
        val temp = File(destination.path + ".new")
        folder.resolve("preview.png").checkedCopy(temp)
        check(temp.renameTo(destination))
    } else destination.delete()
    Artwork.invalidate(target)
}

internal fun Context.live(pkg: String): File {
    require(pkg.matches(Regex("com[.]multiclone[.]inst_[0-9a-f]{32}")))
    return File(filesDir, "clones/$pkg")
}

internal fun Context.alias(c: Clone, specific: Boolean) = if (specific) c.pkg else "mc_shared"

internal class Packages(private val ctx: Context) {
    private val pm = ctx.packageManager

    // v2 has a source identity, a final PNG and signed APKs, but no original byte hashes.
    fun current(c: Clone): Revision {
        c.revision?.let { return it }
        val dir = ctx.live(c.pkg)
        val info = pm.getPackageArchiveInfo(dir.resolve("base.apk").path, signingFlags) ?: throw Issue(R.string.bad_manifest)
        if (info.packageName != c.pkg || c.identity.substringBefore(':').toLongOrNull() != info.code())
            throw Issue(R.string.config_changed)
        val cert = info.signer()
        val specific = runCatching { Keys.load(ctx, c.pkg).digest == cert }.getOrDefault(false)
        val (a, p) = inspectContract(dir.apks())
        return Revision(c.original, c.pkg, info.code(), info.versionName ?: info.code().toString(),
            c.created, c.created, "", emptyList(), cert, c.identity.substringAfter(':', ""),
            PatchConfig(c.title, null, Look(), specific, a,p))
    }

    fun scan(clones: List<Clone>): Map<String, UpdateHint> {
        val result = mutableMapOf<String, UpdateHint>()
        clones.filter { it.installed }.groupBy { it.original }.forEach { (pkg, group) ->
            val source = runCatching { pm.signed(pkg).stamp() }.getOrNull() ?: return@forEach
            for (c in group) {
                val previous = runCatching { current(c) }.getOrNull() ?: continue
                if (source.newerThan(previous)) result[c.pkg] = UpdateHint(previous.installedBaseVersionName,
                    source.name,source.code,source.bytes,source.timestamp,source.base,source.splits)
            }
        }
        return result
    }
}
