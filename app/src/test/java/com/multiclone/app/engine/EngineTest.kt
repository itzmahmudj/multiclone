package com.multiclone.app.engine

import com.android.apksig.ApkSigner
import com.multiclone.app.domain.*
import com.multiclone.app.updates.*
import java.io.File
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.zip.ZipFile
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class EngineTest {
    @Test fun stringPoolRetainsIndicesAndUnicode() {
        for (utf in listOf(0, 256)) {
            val empty = Strings().encode().apply { int(16, utf) }
            val one = Strings(empty)
            val text = "Слой 🚀".repeat(90)
            val index = one.add(text)
            val two = Strings(one.encode())
            val second = two.add("كَلِمَة")
            val three = Strings(two.encode())
            assertEquals(text, three[index])
            assertEquals("كَلِمَة", three[second])
        }
    }

    @Test fun relativeClassesAndAuthorities() {
        val id = Identity("one.app", "two.app", "Two", 1, emptySet())
        assertEquals("one.app.Main", id.qualified(".Main"))
        assertEquals("one.app.Main", id.qualified("Main"))
        assertEquals("other.Main", id.qualified("other.Main"))
        assertEquals("two.app.files", id.unique("one.app.files"))
        assertEquals("two.app.other.files", id.unique("other.files"))
    }

    @Test fun countersAndInput() {
        val draft = Draft(SourceApp("pkg", "Demo", "1", 10, 1, false, 1), 5)
        assertTrue(draft.copy(count = "100000").valid)
        assertFalse(draft.copy(count = "0").valid)
        assertFalse(draft.copy(count = "9223372036854775807").valid)
        assertFalse(draft.copy(name = "    ").valid)
        assertEquals("Demo #5", draft.label(5))
    }

    @Test fun rejectMalformedChunks() {
        assertThrows(IllegalArgumentException::class.java) {
            ByteArray(12).apply { short(2, 8); int(4, 12) }.children()
        }
        assertThrows(IllegalArgumentException::class.java) { IconTable.iconId(256) }
    }

    @Test fun tableAndAdaptiveXml() {
        val table = IconTable.edit(null, "dev.example", 1, true)
        assertEquals(1, IconTable.typeCount(table))
        val xml = IconTable.adaptive(IconTable.iconId(1))
        assertEquals(3, xml.children().count { xml.u16(it) == 0x102 })
    }

    @Test fun singleApk() = roundTrip(false)
    @Test fun splitApks() = roundTrip(true)

    private fun roundTrip(split: Boolean) {
        val dir = File("build/fixtures")
        assumeTrue("Run bash app/src/test/fixtures/make.sh first", File(dir, "test.p12").isFile)
        val store = KeyStore.getInstance("PKCS12")
        val password = "testonly".toCharArray()
        File(dir, "test.p12").inputStream().use { store.load(it, password) }
        val signer = ApkSigner.SignerConfig.Builder("MULTI", com.android.apksig.KeyConfig.Jca(store.getKey("testing", password) as PrivateKey),
            listOf(store.getCertificate("testing") as X509Certificate)).build()
        val inputs = (if (split) listOf("base.apk", "fr.apk") else listOf("single.apk")).map { File(dir, it) }
        val target = if (split) "dev.echo.splitcopy" else "dev.echo.singlecopy"
        val phases = mutableListOf<Phase>()
        val png = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=")
        val output = Repackager().build(BuildRequest("dev.echo.sample", target, "Эхо #1", inputs,
            File(dir, target), { png }, { signer })) { phases.add(it) }
        assertEquals(inputs.size, output.size)
        assertEquals(Phase.entries.dropLast(1), phases)
        val stamp = SourceVersion(1,"1.0",1,inputs.first().digest(),inputs.drop(1).map { it.digest() },
            inputs.sumOf { it.length() },"publisher")
        val revision = stamp.record("dev.echo.sample",target,"Эхо #1","cert",Look(),true,true,output)
        val saved = revision.appliedPatchConfig
        val contract = inspectContract(inputs, Identity("dev.echo.sample",target,saved.name,0x7f010000,emptySet()))
        UpdateRules.contract(revision,target,contract.first,contract.second)
        assertTrue(saved.authorities.any { it.contains("$target.files;$target.other.demo.files") })
        assertTrue(saved.permissions.any { it.contains("$target.LOCAL") })
        assertEquals("clone_icons/$target.png",saved.customIconPath)
        if (!split) {
            val newer = File(dir,"newer.apk")
            val second = Repackager().build(BuildRequest("dev.echo.sample",revision.clonePackageName,saved.name,
                listOf(newer),File(dir,"upgraded"),{ File(dir,"$target/preview.png").readBytes() },{ signer })) {}
            val secondRev = stamp.copy(code = 2,name = "2.0",base = newer.digest()).record("dev.echo.sample",
                target,saved.name,"cert",saved.look,true,true,second)
            assertEquals(revision.clonePackageName,secondRev.clonePackageName)
            assertEquals(saved,secondRev.appliedPatchConfig)
            ZipFile(second.first()).use { z ->
                assertArrayEquals(png,z.getInputStream(z.getEntry(IconTable.PNG)).readBytes())
            }
        }
        output.forEachIndexed { index, file ->
            ZipFile(file).use { zip ->
                fun data(key: String) = zip.getInputStream(zip.getEntry(key)).use { it.readBytes() }
                val bytes = data("AndroidManifest.xml")
                val pool = Strings(bytes.chunk(bytes.children().first()))
                val strings = (0 until pool.count).map { pool[it] }
                assertTrue(target in strings)
                if (index == 0) {
                    assertTrue("Эхо #1" in strings)
                    assertTrue("dev.echo.sample.Hello" in strings)
                    assertTrue("$target.files;$target.other.demo.files" in strings)
                    assertTrue("$target.LOCAL" in strings)
                    assertArrayEquals(File(dir, "classes.dex").readBytes(), data("classes.dex"))
                    assertArrayEquals(png, data(IconTable.PNG))
                    assertNotNull(zip.getEntry(IconTable.XML))
                }
            }
        }
    }
}
