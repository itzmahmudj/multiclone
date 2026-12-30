package com.multiclone.app

import dev.multiclone.cache.CacheFiles
import java.io.*
import java.nio.file.Files
import java.util.zip.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class CacheFilesTest {
    @get:Rule val dir = TemporaryFolder()
    private lateinit var cache: File
    private lateinit var code: File
    private lateinit var user: File
    private lateinit var scratch: File
    private lateinit var files: CacheFiles
    private val info = """{"name":"Sample","size":8}"""
    @Before fun init() {
        cache = dir.newFolder("cache")
        code = dir.newFolder("code_cache")
        user = dir.newFile("preferences")
        scratch = dir.newFolder("no_backup")
        user.writeText("kept")
        File(cache, "images").mkdir()
        File(cache, "images/тест").writeText("photo")
        File(code, "file").writeText("dex")
        files = CacheFiles(dir.root, scratch)
    }

    @Test fun saveClearAndRestore() {
        val out = ByteArrayOutputStream()
        var bytes = 0L
        assertArrayEquals(longArrayOf(8,4), files.sizes())
        files.pack(out, info, 8) { bytes = it }
        assertEquals(8L, bytes)
        ZipInputStream(out.toByteArray().inputStream()).use {
            assertEquals("manifest.json", it.nextEntry.name)
            assertEquals(info, it.readBytes().decodeToString())
        }
        files.clear()
        assertArrayEquals(longArrayOf(0,4), files.sizes())
        File(code, "unrelated").writeText("new")
        files.restore(out.toByteArray().inputStream(), info, 8) { }
        assertEquals("photo", File(cache, "images/тест").readText())
        assertEquals("dex", File(code, "file").readText())
        assertFalse(File(code,"unrelated").exists())
        assertEquals("kept", user.readText())
    }

    @Test fun rejectEscapesAndOversizeBeforeReplacingCache() {
        for (name in listOf("cache/../preferences", "../etc", "/cache/foo", "code_cache/../../x",
            "cache/./a", "database/private", "cache/..\\x", "cache/too-large")) {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use {
                it.putNextEntry(ZipEntry("manifest.json"))
                it.write(info.toByteArray())
                it.closeEntry()
                it.putNextEntry(ZipEntry(name))
                it.write(ByteArray(if (name.endsWith("large")) 16 else 8))
            }
            assertThrows(IOException::class.java) {
                files.restore(out.toByteArray().inputStream(), info, 8) {}
            }
            assertEquals("kept", user.readText())
            assertEquals("dex", File(code, "file").readText())
        }
    }

    @Test fun neverFollowLinksAndDetectChangedSize() {
        Files.createSymbolicLink(File(cache,"link").toPath(),user.toPath())
        assertEquals(8L, files.sizes()[0])
        assertThrows(IOException::class.java) { files.pack(ByteArrayOutputStream(), info, 7) {} }
        files.clear()
        assertEquals("kept", user.readText())
    }

    @Test fun recoverPartialSwap() {
        val old = File(scratch, "mc-transaction/old/cache").apply { mkdirs() }
        File(cache,"images").renameTo(File(old,"images"))
        CacheFiles(dir.root, scratch)
        assertEquals("photo",File(cache,"images/тест").readText())
    }
}
