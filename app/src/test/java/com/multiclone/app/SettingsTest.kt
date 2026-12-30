package com.multiclone.app

import android.app.Application
import android.content.*
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.core.app.ApplicationProvider
import com.multiclone.app.data.*
import com.multiclone.app.domain.*
import com.multiclone.app.ui.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    @Test fun independentGatesAndCancel() {
        val create = Task.Create(Draft(SourceApp("com.a","A","1",100,1,false,1),1))
        val row = Clone("com.a","com.b","B",1,100,1,false,1)
        val one = Prefs(guardCreate = true)
        val two = Prefs(guardDelete = true)
        val upgrade = Task.Upgrade(listOf(row),UpdateOptions())
        assertFalse(upgrade.needsAuth(Prefs()))
        assertTrue(upgrade.needsAuth(one))
        assertTrue(upgrade.needsAuth(two))
        assertTrue(create.needsAuth(one))
        assertFalse(create.needsAuth(two))
        for (task in listOf(Task.Remove(row, true, true),Task.Clear(row,true),Task.Clear(row,false),Task.Save(row))) {
            assertFalse(task.needsAuth(one))
            assertTrue(task.needsAuth(two))
        }
        assertTrue(Task.Protection(true,false).needsAuth(Prefs()))
        val vm = MultiViewModel(app)
        vm.request(Task.Protection(false,true))
        vm.authResult(false)
        assertFalse(vm.screen.value.prefs.guardDelete)
        vm.request(Task.Protection(true,true))
        vm.authResult(false, true)
        assertEquals(Panel.NeedLock, vm.screen.value.panel)
        assertFalse(vm.screen.value.prefs.guardCreate)
    }

    @Test fun localeAndPersistence() {
        for ((language, expected) in listOf("en" to "Settings", "ru" to "Настройки", "de" to "Settings")) {
            val config = Configuration(app.resources.configuration).apply { setLocale(Locale(language)) }
            assertEquals(expected, app.createConfigurationContext(config).getString(R.string.settings))
        }
        val model = MultiViewModel(app)
        model.mode(Mode.Dark)
        model.dynamic(true)
        model.auto(true)
        assertEquals(model.screen.value.prefs, MultiViewModel(app).screen.value.prefs)
    }

    @Test @Config(sdk = [29, 35]) fun iconCycle() {
        val icons = LauncherIcons(app)
        val pm = app.packageManager
        for (icon in LauncherIcon.entries + LauncherIcon.Classic) {
            assertTrue(app.getDrawable(icon.artwork) is AdaptiveIconDrawable)
            icons.switch(icon)
            assertEquals(icon, icons.current())
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(app.packageName)
            val matches = pm.queryIntentActivities(intent, 0)
            assertEquals(1, matches.size)
            assertEquals(icons.component(icon).className, matches.single().activityInfo.name)
            assertEquals(MainActivity::class.java.name, matches.single().activityInfo.targetActivity)
        }
    }
}
