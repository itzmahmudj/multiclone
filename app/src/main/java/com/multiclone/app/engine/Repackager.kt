package com.multiclone.app.engine

import com.multiclone.app.R
import com.multiclone.app.domain.Issue

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import com.multiclone.app.domain.Phase
import java.io.File
import java.io.InputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

private const val MANIFEST = "AndroidManifest.xml"
private const val TABLE = "resources.arsc"
private val signature = Regex("META-INF/(MANIFEST[.]MF|[^/]+[.](SF|RSA|DSA|EC)|SIG-[^/]+)", RegexOption.IGNORE_CASE)

internal data class BuildRequest(
    val source: String,
    val target: String,
    val label: String,
    val input: List<File>,
    val folder: File,
    val icon: () -> ByteArray,
    val signer: () -> ApkSigner.SignerConfig,
    val authority: (Int) -> String? = { null }
)

/** The first input is base.apk. Split identity, dependencies, native libraries and DEX stay intact. */
internal class Repackager(private val check: () -> Unit = {}) {
    private val buffer = ByteArray(128 * 1024)

    private fun ZipFile.readPart(name: String): ByteArray? {
        val e = getEntry(name) ?: return null
        val limit = if (name == TABLE) minOf(64L shl 20, Runtime.getRuntime().maxMemory() / 9)
            else 8L shl 20
        if (e.size !in 1..limit) throw Issue(R.string.big)
        val bytes = ByteArray(e.size.toInt())
        getInputStream(e).use { input ->
            java.io.DataInputStream(input).readFully(bytes)
            require(input.read() == -1)
        }
        return bytes
    }

    fun build(request: BuildRequest, progress: (Phase) -> Unit): List<File> = with(request) {
        progress(Phase.Extract)
        require(input.isNotEmpty() && source != target)
        require(folder.isDirectory || folder.mkdirs())
        val declared = mutableSetOf<String>()
        var free = 1
        var baseType: Int? = null
        var first = 0
        val manifests = input.map { apk ->
            check()
            ZipFile(apk).use { zip ->
                if (zip.getEntry(IconTable.XML) != null || zip.getEntry(IconTable.PNG) != null) {
                    throw Issue(R.string.already)
                }
                zip.readPart(TABLE)?.let { table ->
                    free = maxOf(free, IconTable.typeCount(table) + 1)
                    IconTable.mipmap(table)?.let { (t, count) ->
                        if (apk == input.first()) baseType = t
                        if (t == baseType) first = maxOf(first, count)
                    }
                }
                Manifest(zip.readPart(MANIFEST) ?: throw Issue(R.string.bad_manifest))
                    .also { declared.addAll(it.permissions) }
            }
        }
        val type = baseType ?: free
        val id = IconTable.iconId(type, first)
        val who = Identity(source, target, label, id, declared, authority)
        progress(Phase.Patch)
        val patched = manifests.mapIndexed { i, manifest ->
            check()
            manifest.patch(who, i == 0)
        }
        progress(Phase.Morph)
        val png = icon()
        File(folder, "preview.png").writeBytes(png)
        val adaptive = IconTable.adaptive(id)
        val key by lazy { signer() }
        val unsigned = File(folder, "pending.tmp")
        input.mapIndexed { i, apk ->
            check()
            val output = File(folder, if (i == 0) "base.apk" else "split_$i.apk")
            ZipFile(apk).use { zip ->
                val data = zip.readPart(TABLE)
                val table = if (i == 0 || data != null) IconTable.edit(data, target, type, i == 0, first) else null
                ZipOutputStream(unsigned.outputStream().buffered(128 * 1024)).use { out ->
                    out.setLevel(2)
                    out.put(MANIFEST, patched[i])
                    if (table != null) out.put(TABLE, table)
                    if (i == 0) {
                        out.put(IconTable.XML, adaptive)
                        out.put(IconTable.PNG, png)
                    }
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        check()
                        val e = entries.nextElement()
                        if (e.isDirectory || e.name == MANIFEST || e.name == TABLE ||
                            e.name == "stamp-cert-sha256" || signature.matches(e.name)) continue
                        require(!e.name.startsWith('/') && ".." !in e.name.split('/'))
                        val item = ZipEntry(e.name)
                        if (e.method == ZipEntry.STORED) {
                            item.method = ZipEntry.STORED
                            item.size = e.size
                            item.compressedSize = e.size
                            item.crc = e.crc
                        }
                        out.putNextEntry(item)
                        zip.getInputStream(e).use { out.transfer(it) }
                        out.closeEntry()
                    }
                }
            }
            if (i == 0) progress(Phase.Sign)
            check()
            ApkSigner.Builder(listOf(key))
                .setInputApk(unsigned).setOutputApk(output)
                .setMinSdkVersion(26)
                .setV1SigningEnabled(true).setV2SigningEnabled(true)
                .setV3SigningEnabled(true).setV4SigningEnabled(false)
                .setAlignmentPreserved(false).setLibraryPageAlignmentBytes(16384)
                .build().sign()
            unsigned.delete()
            check()
            val verified = ApkVerifier.Builder(output)
                .setMinCheckedPlatformVersion(26).setMaxCheckedPlatformVersion(35)
                .build().verify()
            if (!verified.isVerified || !verified.isVerifiedUsingV2Scheme ||
                !verified.isVerifiedUsingV3Scheme) throw Issue(R.string.bad_sign)
            output
        }
    }

    private fun ZipOutputStream.transfer(input: InputStream) {
        while (true) {
            check()
            val n = input.read(buffer)
            if (n < 0) return
            write(buffer, 0, n)
        }
    }

    private fun ZipOutputStream.put(name: String, data: ByteArray) {
        putNextEntry(ZipEntry(name).apply {
            method = ZipEntry.STORED
            size = data.size.toLong()
            compressedSize = size
            crc = CRC32().apply { update(data) }.value
        })
        write(data)
        closeEntry()
    }
}
