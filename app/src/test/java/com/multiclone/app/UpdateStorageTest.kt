package com.multiclone.app

import android.app.Application
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.multiclone.app.data.Photos
import com.multiclone.app.domain.*
import com.multiclone.app.updates.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UpdateStorageTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val pkg = "com.multiclone.inst_0123456789abcdef0123456789abcdef"
    @Test fun metadataRoundTripAndIconBinding() {
        val style = Look(-60f,.5f,90f,true,false)
        val change = PatchConfig("Photo #2","clone_icons/$pkg.png",style,true,listOf("P=$pkg.files"),listOf("$pkg.priv"))
        val rev = Revision("dev.test",pkg,4294967300,"3",59,45,"hash",listOf("fr"),"key","owner",change)
        assertEquals(rev, Revision.read(JSONObject(rev.put(JSONObject()).toString())))
        val photo = Bitmap.createBitmap(1400,600,Bitmap.Config.ARGB_8888)
        photo.eraseColor(0xff6039de.toInt())
        val raw = File(Photos.crop(ctx,photo,1.8f,23f,-30f))
        val icon = Photos.render(raw,style,2)
        assertEquals(512,icon.width)
        assertEquals(512,icon.height)
        val dir = ctx.live(pkg)
        raw.checkedCopy(dir.resolve("photo.png"))
        dir.resolve("preview.png").durable(com.multiclone.app.data.Artwork.png(icon))
        ctx.bindIcon(pkg,dir)
        assertEquals(dir.resolve("preview.png").digest(),File(ctx.filesDir,change.customIconPath!!).digest())
    }

    @Test fun interruptedPatchKeepsOriginalAndReopensDatabase() = runBlocking {
        val db = Journal.open(ctx)
        val id = db.begin(pkg,true,false)
        val dir = ctx.live(pkg)
        dir.resolve("base.apk").durable("working".toByteArray())
        val tmp = File(ctx.filesDir,"staging/new/$id")
        tmp.resolve("base.apk").durable("incomplete".toByteArray())
        db.move(id,Step.PATCHING)
        db.close()
        Updater(ctx).recoverAll()
        assertEquals(Step.ROLLED_BACK,db.get(id).phase)
        assertFalse(tmp.exists())
        assertEquals("working",dir.resolve("base.apk").readText())
        assertTrue(db.active().isEmpty())
    }

    @Test fun localRenameResumesAfterProcessDeathExactlyOnce() = runBlocking {
        val db = Journal.open(ctx)
        val id = db.begin(pkg,true,true)
        val next = File(ctx.filesDir,"staging/new/$id")
        next.resolve("info.json").durable("{}".toByteArray())
        next.resolve("base.apk").durable("new".toByteArray())
        val dir = ctx.live(pkg)
        dir.deleteRecursively()
        File(ctx.filesDir,"staging/old/$id/base.apk").durable("old".toByteArray())
        db.move(id,Step.INSTALLING)
        repeat(2) { Updater(ctx).recoverAll() }
        assertEquals("new",dir.resolve("base.apk").readText())
        assertEquals(Step.VERIFIED, db.get(id).phase)
        assertFalse(next.exists())
    }

    @Test fun wrongSessionAndDuplicateAcknowledgmentIgnored() {
        val db = Journal.open(ctx)
        val id = db.begin(pkg,false,false)
        db.move(id,Step.INSTALLING,231)
        db.acknowledge(id,232,true)
        assertEquals(0,db.get(id).ack)
        db.acknowledge(id,231,false)
        db.acknowledge(id,231,true)
        assertEquals(-1,db.get(id).ack)
        db.move(id,Step.ROLLED_BACK)
    }
    @Test fun packageWatcherOnlyReportsUpdates() {
        val events = mutableListOf<String>()
        val receiver = PackageWatcher { events.add(it) }
        val added = android.content.Intent(android.content.Intent.ACTION_PACKAGE_ADDED,
            android.net.Uri.parse("package:dev.echo.sample"))
        receiver.onReceive(ctx,added)
        assertTrue(events.isEmpty())
        receiver.onReceive(ctx,added.putExtra(android.content.Intent.EXTRA_REPLACING,true))
        receiver.onReceive(ctx,android.content.Intent(android.content.Intent.ACTION_PACKAGE_REPLACED,added.data))
        assertEquals(listOf("dev.echo.sample","dev.echo.sample"),events)
    }
}
