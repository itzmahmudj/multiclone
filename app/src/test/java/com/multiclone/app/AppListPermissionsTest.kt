@file:Suppress("DEPRECATION")
package com.multiclone.app

import android.app.Application
import android.content.Intent
import android.content.pm.*
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.multiclone.app.data.*
import com.multiclone.app.ui.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppListPermissionsTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val pm get() = shadowOf(app.packageManager)
    private val permission = AppListPermissions.PERMISSION

    private fun addPackage(id: String, system: Boolean): ApplicationInfo {
        val info = ApplicationInfo().apply {
            packageName = id
            sourceDir = app.applicationInfo.sourceDir
            if (system) flags = flags or ApplicationInfo.FLAG_SYSTEM
        }
        pm.installPackage(PackageInfo().apply { packageName = id; applicationInfo = info })
        return info
    }

    private fun vendor(id: String = "vendor.os.permission", system: Boolean = true) {
        addPackage(id, system)
        pm.addPermissionInfo(PermissionInfo().apply {
            name = permission
            packageName = id
            protectionLevel = PermissionInfo.PROTECTION_DANGEROUS
        })
        shadowOf(app).denyPermissions(permission)
    }

    @Test @Config(sdk = [29,35]) fun standardAndroidNoRuntimeRequest() {
        val access = AppListPermissions(app)
        assertEquals(ListAccess.Available, access.status(false))
        assertEquals(ListAccess.Available, access.status(true))
        val fallback = access.editors().last()
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, fallback.action)
        assertEquals("package:" + app.packageName, fallback.dataString)
        assertFalse(access.editors().any { it.action == Settings.ACTION_USAGE_ACCESS_SETTINGS })
    }

    @Test fun thirdPartyCannotIntroducePermission() {
        vendor(system = false)
        Settings.Secure.putInt(app.contentResolver, AppListPermissions.OEM_SWITCH, 1)
        assertEquals(ListAccess.Available, AppListPermissions(app).status(false))
    }

    @Test fun disabledOemFeatureIsNotRequested() {
        vendor()
        Settings.Secure.putInt(app.contentResolver, AppListPermissions.OEM_SWITCH, 0)
        assertEquals(ListAccess.Available, AppListPermissions(app).status(false))
    }

    @Test fun denialPersistsUntilAccessChanges() {
        vendor()
        Settings.Secure.putInt(app.contentResolver, AppListPermissions.OEM_SWITCH, 1)
        val vm = MultiViewModel(app)
        assertEquals(ListAccess.Request, vm.screen.value.listAccess)
        assertFalse(vm.screen.value.accepted)
        assertFalse(vm.screen.value.scanning)
        vm.accept()
        assertEquals(Effect.RequestAppList, runBlocking { withTimeout(1500) { vm.events.first() } })
        vm.appListResult(false)
        assertFalse(vm.screen.value.scanning)
        assertTrue(vm.screen.value.apps.isEmpty())
        assertEquals(ListAccess.Settings, vm.screen.value.listAccess)
        vm.openListAccess()
        assertEquals(Effect.AppListSettings, runBlocking { withTimeout(1500) { vm.events.first() } })
        val next = MultiViewModel(app)
        assertEquals(ListAccess.Settings, next.screen.value.listAccess)
        shadowOf(app).grantPermissions(permission)
        next.resume()
        assertEquals(ListAccess.Available, next.screen.value.listAccess)
        shadowOf(app).denyPermissions(permission)
        next.resume()
        assertEquals(ListAccess.Request, next.screen.value.listAccess)
        assertTrue(next.screen.value.apps.isEmpty())
    }

    @Test fun xiaomiGrantAndTrustedEditor() {
        vendor("com.lbe.security.miui")
        val access = AppListPermissions(app)
        assertEquals(ListAccess.Request, access.status(false))
        val editor = "android.intent.action.MANAGE_APP_PERMISSION"
        val owner = addPackage("vendor.system.editor", true)
        val settings = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                name = "vendor.system.editor.Settings"
                packageName = owner.packageName
                applicationInfo = owner
                exported = true
                enabled = true
            }
            isDefault = true
        }
        pm.addResolveInfoForIntent(Intent(editor), settings)
        val direct = access.editors().first()
        assertEquals(editor, direct.action)
        assertEquals(owner.packageName, direct.component?.packageName)
        assertEquals(app.packageName, direct.getStringExtra(Intent.EXTRA_PACKAGE_NAME))
        assertEquals(permission, direct.getStringExtra("android.intent.extra.PERMISSION_NAME"))
        shadowOf(app).grantPermissions(permission)
        assertEquals(ListAccess.Available, access.status(true))
    }

    @Test fun noAccessToPrivilegedEditorFallsBackToAppDetails() {
        vendor()
        val owner = addPackage("vendor.settings", true)
        val editor = "android.intent.action.MANAGE_APP_PERMISSION"
        pm.addResolveInfoForIntent(Intent(editor), ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                name = "vendor.settings.Protected"
                packageName = owner.packageName
                applicationInfo = owner
                exported = true
                enabled = true
                permission = "vendor.settings.INTERNAL"
            }
            isDefault = true
        })
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, AppListPermissions(app).editors().first().action)
    }

    @Test fun emptyPersonalProfileIsNotADenial() {
        val catalog = LocalCatalog(app)
        app.packageManager.getInstalledPackages(0).filter { it.packageName != app.packageName }
            .forEach { pm.removePackage(it.packageName) }
        assertThrows(SecurityException::class.java) { catalog.scan(false) }
        addPackage("vendor.system.app", true)
        assertTrue(catalog.scan(false).isEmpty())
        assertEquals(listOf("vendor.system.app"), catalog.scan(true).map { it.pkg })
    }
}
