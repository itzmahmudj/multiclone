@file:Suppress("DEPRECATION")
package com.multiclone.app

import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multiclone.app.data.LocalCatalog
import com.multiclone.app.domain.Draft
import com.multiclone.app.domain.Look
import com.multiclone.app.domain.Step
import com.multiclone.app.domain.UpdateOptions
import com.multiclone.app.updates.*
import com.multiclone.app.data.Photos
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith

/** Requires dev.echo.sample from src/test/fixtures. No installation or external storage permission. */
@RunWith(AndroidJUnit4::class)
class OnDeviceTest {
    @Test fun cloneFixture() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val catalog = LocalCatalog(ctx)
        val app = catalog.scan(false).find { it.pkg == "dev.echo.sample" }
        assumeNotNull(app)
        val bitmap = android.graphics.Bitmap.createBitmap(620,520,android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xff328eda.toInt())
        val path = Photos.crop(ctx,bitmap,1.1f,0f,0f)
        val draft = Draft(app!!, catalog.next(app), name = "Эхо", photo = path,
            look = Look(hue = 90f, rotation = 90f, flip = true))
        val row = runBlocking { catalog.create(draft, draft.number) {} }
        try {
            val files = catalog.files(row)
            assertEquals(app.parts, files.size)
            val apk = files.first().absolutePath
            val pm = ctx.packageManager
            val pkg = requireNotNull(pm.getPackageArchiveInfo(apk, 0))
            assertEquals(row.pkg, pkg.packageName)
            val info = requireNotNull(pkg.applicationInfo)
            info.sourceDir = apk
            info.publicSourceDir = apk
            assertEquals(row.title, info.loadLabel(pm).toString())
            assertTrue(pm.getResourcesForApplication(info).getDrawable(info.icon, null) is AdaptiveIconDrawable)
            assertTrue(catalog.clones().any { it.pkg == row.pkg })
            val updater = Updater(ctx)
            val revision = requireNotNull(row.revision)
            val current = File(ctx.filesDir,requireNotNull(revision.appliedPatchConfig.customIconPath))
            val icon = current.digest()
            assertTrue(updater.inspect(row).signature)
            val tx = runBlocking { updater.begin(row,UpdateOptions(title = "Echo #2")) {} }
            assertEquals(Step.VERIFIED,runBlocking { updater.status(tx) })
            val edited = catalog.clones().single { it.pkg == row.pkg }
            val changed = requireNotNull(edited.revision)
            assertEquals("Echo #2",edited.title)
            assertEquals(revision.signingCertSha256,changed.signingCertSha256)
            assertEquals(revision.appliedPatchConfig.authorities,changed.appliedPatchConfig.authorities)
            assertEquals(icon,current.digest())
            val before = updater.history(row).single()
            val recovery = runBlocking { updater.begin(edited,UpdateOptions(restore = before.id)) {} }
            assertEquals(Step.VERIFIED,runBlocking { updater.status(recovery) })
            assertEquals(row.title,catalog.clones().single { it.pkg == row.pkg }.title)
        } finally {
            File(path).delete()
            val updater = Updater(ctx)
            updater.history(row).forEach { updater.remove(it) }
            catalog.forget(row)
        }
    }
}
