@file:Suppress("DEPRECATION")
package com.multiclone.app.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.net.Uri
import android.os.Process
import android.provider.Settings

enum class ListAccess { Available, Request, Settings, Restricted }

/** Android grants QUERY_ALL_PACKAGES at install time. Some vendor builds also
 * implement T/TAF 108-2022, or the Xiaomi runtime permission of the same name. */
class AppListPermissions(private val context: Context) {
    companion object {
        const val PERMISSION = "com.android.permission.GET_INSTALLED_APPS"
        internal const val OEM_SWITCH = "oem_installed_apps_runtime_permission_enable"
    }

    private val pm get() = context.packageManager
    private val pkg get() = context.packageName

    private fun ApplicationInfo.isSystem() = flags and
        (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0

    private fun supportsRequest(): Boolean = runCatching {
        val info = pm.getPermissionInfo(PERMISSION, 0)
        if (!pm.getApplicationInfo(info.packageName, 0).isSystem()) return@runCatching false
        if (info.packageName == "com.lbe.security.miui") return@runCatching true
        val enabled = runCatching {
            Settings.Secure.getInt(context.contentResolver, OEM_SWITCH, -1)
        }.getOrDefault(-1)
        enabled == 1 || (enabled == -1 &&
            info.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE == PermissionInfo.PROTECTION_DANGEROUS)
    }.getOrDefault(false)

    fun status(previouslyDenied: Boolean): ListAccess = when {
        !supportsRequest() || context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED ->
            ListAccess.Available
        previouslyDenied -> ListAccess.Settings
        else -> ListAccess.Request
    }

    // Most systems reserve the per-permission editor for privileged callers.
    // Only use a system activity when it is exported and open to this process.
    private fun resolveOpenEditor(intent: Intent): Intent? = runCatching {
        val target = pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            .mapNotNull { it.activityInfo }
            .firstOrNull { activity ->
                activity.exported && activity.enabled && activity.applicationInfo.isSystem() &&
                    (activity.permission.isNullOrEmpty() ||
                        context.checkSelfPermission(activity.permission) == PackageManager.PERMISSION_GRANTED)
            } ?: return@runCatching null
        intent.setComponent(ComponentName(target.packageName, target.name))
    }.getOrNull()

    fun editors(): Sequence<Intent> = sequence {
        if (supportsRequest()) {
            resolveOpenEditor(Intent("android.intent.action.MANAGE_APP_PERMISSION")
                .putExtra(Intent.EXTRA_PACKAGE_NAME, pkg)
                .putExtra("android.intent.extra.PERMISSION_NAME", PERMISSION)
                .putExtra(Intent.EXTRA_USER, Process.myUserHandle()))?.let { yield(it) }
        }
        resolveOpenEditor(Intent("miui.intent.action.APP_PERM_EDITOR")
            .setPackage("com.miui.securitycenter")
            .putExtra("extra_pkgname", pkg))?.let { yield(it) }
        resolveOpenEditor(Intent("android.intent.action.MANAGE_APP_PERMISSIONS")
            .putExtra(Intent.EXTRA_PACKAGE_NAME, pkg)
            .putExtra(Intent.EXTRA_USER, Process.myUserHandle()))?.let { yield(it) }
        yield(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null)))
    }
}
