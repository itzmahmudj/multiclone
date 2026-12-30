package com.multiclone.app

import com.multiclone.app.domain.*
import com.multiclone.app.data.Photos
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class UpdateRulesTest {
    private val source = SourceVersion(5_000_000_000L,"3.0",23,"base",listOf("fr","de"),1500,"publisher")
    private val config = PatchConfig("Echo #1","clone_icons/clone.png",Look(15f),true,listOf("p=clone.files"),listOf("clone.READ"))
    private val saved = Revision("original","clone",source.code,source.name,30,source.timestamp,
        source.base,source.splits,"signer",source.certificate,config)

    @Test fun compares64BitCodesAndEveryPart() {
        assertTrue(source.copy(code = source.code+1).newerThan(saved))
        assertFalse(source.copy(code = source.code-1,base = "another").newerThan(saved))
        assertFalse(source.copy(timestamp = 65).newerThan(saved))
        assertTrue(source.copy(base = "changed").newerThan(saved))
        assertTrue(source.copy(splits = listOf("fr")).newerThan(saved))
        assertTrue(source.copy(timestamp = 25).newerThan(saved.copy(baseSha256 = "")))
        assertFalse(source.copy(timestamp = 10).newerThan(saved.copy(baseSha256 = "")))
        UpdateRules.version(source.code,source.code)
        assertEquals(R.string.older_version,assertThrows(Issue::class.java) {
            UpdateRules.version(source.code-1,source.code)
        }.id)
    }

    @Test fun mismatchIsTerminalBeforeAnyOperation() {
        UpdateRules.signature("a","a","a")
        for ((installed,key) in listOf("a" to "b","b" to "a","b" to "b","a" to "")) {
            val error = assertThrows(Issue::class.java) { UpdateRules.signature("a",installed,key) }
            assertEquals(R.string.signer_mismatch,error.id)
        }
        val root = File("src/main/java/com/multiclone/app")
        val sources = root.resolve("updates").walk().filter { it.extension == "kt" }.toList() +
            root.resolve("data/PackageActions.kt")
        assertTrue(sources.size >= 5)
        for (src in sources) {
            listOf("ACTION_DELETE","ACTION_UNINSTALL_PACKAGE",".uninstall(",".forget(",".clearApplicationUserData(")
                .forEach { forbidden -> assertFalse(src.name,src.readText().contains(forbidden)) }
        }
        val engine = root.resolve("updates/Updater.kt").readText().substringAfter("suspend fun begin")
        assertTrue(engine.indexOf("key(c,old)") in 1 until engine.indexOf("snapshot(live,id)"))
        assertTrue(engine.indexOf("snapshot(live,id)") < engine.indexOf("installPackages("))
    }

    @Test fun providerAndPermissionGuard() {
        UpdateRules.contract(saved,"clone",config.authorities,config.permissions)
        assertThrows(Issue::class.java) { UpdateRules.contract(saved,"other",config.authorities,config.permissions) }
        assertThrows(Issue::class.java) { UpdateRules.contract(saved,"clone",listOf("p=other"),config.permissions) }
        assertThrows(Issue::class.java) { UpdateRules.contract(saved,"clone",config.authorities,emptyList()) }
    }

    @Test fun recoveryNeverPromotesUncommittedWork() {
        Step.entries.takeWhile { it != Step.INSTALLING }.forEach {
            assertEquals(Recovery.DISCARD_DRAFT, UpdateRules.recovery(it,false,true,true))
        }
        assertEquals(Recovery.PUBLISH, UpdateRules.recovery(Step.INSTALLING,false,true,true))
        assertEquals(Recovery.PUBLISH, UpdateRules.recovery(Step.INSTALLING,false,false,true))
        assertEquals(Recovery.WAIT, UpdateRules.recovery(Step.INSTALLING,true,false,false))
        assertEquals(Recovery.WAIT, UpdateRules.recovery(Step.INSTALLING,false,true,false))
        assertEquals(Recovery.DISCARD_DRAFT, UpdateRules.recovery(Step.INSTALLING,false,false,false))
        assertEquals(Recovery.COMPLETE, UpdateRules.recovery(Step.VERIFIED,false,false,false))
    }

    @Test fun decodingBounded() {
        assertEquals(1,Photos.sample(1200,1600))
        assertEquals(8,Photos.sample(9600,8200))
        assertThrows(IllegalArgumentException::class.java) { Photos.sample(0,1024) }
    }
}
