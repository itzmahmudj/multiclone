@file:Suppress("DEPRECATION")
package com.multiclone.app

import android.app.Application
import android.content.*
import android.content.pm.*
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.test.core.app.ApplicationProvider
import com.multiclone.app.data.*
import com.multiclone.app.domain.Clone
import dev.multiclone.cache.CacheProvider
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.util.zip.ZipFile

/** Real host and cache provider with an in-process package registry and a file-backed test MediaStore. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CacheBridgeTest {
    @get:Rule val folder = TemporaryFolder()
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val pkg = "com.multiclone.inst_" + "a".repeat(32)
    private val row = Clone(pkg, "dev.echo.sample", "Sample #1", 1, 120, 1, true, 1L, "1:sample")
    private val authority = "$pkg.mc_cache"
    private lateinit var cache: File
    private lateinit var archive: File
    private lateinit var store: CacheStore
    private lateinit var provider: CacheProvider
    private lateinit var media: Media
    private class Media(val file: File) : ContentProvider() {
        var path: String? = null
        var name: String? = null
        var published = false
        override fun onCreate() = true
        override fun insert(uri: Uri, values: ContentValues?): Uri {
            name = values!!.getAsString(OpenableColumns.DISPLAY_NAME)
            path = values.getAsString(MediaStore.MediaColumns.RELATIVE_PATH)
            return Uri.withAppendedPath(uri, "1")
        }
        override fun openFile(uri: Uri, mode: String) = ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
        override fun getType(uri: Uri) = "application/zip"
        override fun delete(uri: Uri, s: String?, args: Array<out String>?) = if (file.delete()) 1 else 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, args: Array<out String>?): Int {
            published = v?.getAsInteger(MediaStore.MediaColumns.IS_PENDING) == 0
            return 1
        }
        override fun query(uri: Uri, p: Array<out String>?, s: String?, args: Array<out String>?, order: String?) =
            MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf(name)) }
    }

    @Before fun init() {
        val root = folder.newFolder("sample")
        cache = File(root,"cache").apply { mkdir() }
        File(root,"code_cache").mkdir()
        File(root,"no_backup").mkdir()
        File(cache,"token.txt").writeText("one")
        val context = object : ContextWrapper(app) {
            override fun getPackageName() = pkg
            override fun getDataDir() = root
            override fun getCacheDir() = cache
            override fun getCodeCacheDir() = File(root, "code_cache")
            override fun getNoBackupFilesDir() = File(root, "no_backup")
            override fun enforceCallingPermission(permission: String, message: String?) {
                assertEquals(CacheStore.PERMISSION, permission)
            }
        }
        val record = ProviderInfo().apply {
            packageName = pkg
            name = CacheProvider::class.java.name
            authority = this@CacheBridgeTest.authority
            exported = true
            readPermission = CacheStore.PERMISSION
            writePermission = CacheStore.PERMISSION
            applicationInfo = ApplicationInfo().apply { packageName = pkg }
        }
        val info = PackageInfo().apply {
            packageName = pkg
            providers = arrayOf(record)
            signatures = arrayOf(Signature("aa55"))
            applicationInfo = record.applicationInfo
            versionCode = 1
        }
        val pm = shadowOf(app.packageManager)
        pm.installPackage(info)
        val apk = File(app.filesDir, "clones/$pkg/base.apk")
        apk.parentFile!!.mkdirs()
        apk.writeText("app")
        pm.setPackageArchiveInfo(apk.path, info)
        provider = CacheProvider().apply { attachInfo(context, record) }
        shadowOf(provider).setCallingPackage(app.packageName)
        ShadowContentResolver.registerProviderInternal(authority, provider)
        archive = folder.newFile("multi.zip")
        media = Media(archive).apply { attachInfo(app, ProviderInfo().apply {
            authority = "media"
            name = Media::class.java.name
        }) }
        ShadowContentResolver.registerProviderInternal("media", media)
        store = CacheStore(app, LocalCatalog(app))
    }

    @Test fun transferAcrossProviders() {
        assertEquals(Volume(3,0,true), store.stats(row))
        val backup = store.save(row, null) {}
        assertEquals(CacheStore.DEFAULT_FOLDER, media.path)
        assertTrue(media.published)
        assertTrue(media.name!!.startsWith("MultiClone_dev.echo.sample_1_"))
        ZipFile(archive).use { assertNotNull(it.getEntry("manifest.json")) }
        assertEquals(backup,store.list().single())
        store.clear(row)
        assertFalse(File(cache,"token.txt").exists())
        store.restore(row,backup) {}
        assertEquals("one",File(cache,"token.txt").readText())
        store.delete(backup)
        assertFalse(archive.exists())
        assertTrue(store.list().isEmpty())
    }

    @Test fun refusesTamperingAndForeignCaller() {
        val backup = store.save(row, null) {}
        assertFalse(backup.matches(row.copy(identity = "2:new")))
        archive.appendText("corrupted")
        File(cache, "token.txt").writeText("two")
        assertThrows(IllegalStateException::class.java) { store.restore(row,backup) {} }
        assertEquals("two", File(cache,"token.txt").readText())
        shadowOf(provider).setCallingPackage("other.app")
        assertThrows(SecurityException::class.java) { provider.call("clear", null, null) }
        assertEquals("two", File(cache,"token.txt").readText())
    }
}
