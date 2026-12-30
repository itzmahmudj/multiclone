@file:Suppress("DEPRECATION")
package com.multiclone.app

import android.Manifest
import androidx.activity.result.PickVisualMediaRequest
import com.multiclone.app.updates.*
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.*
import androidx.biometric.BiometricPrompt
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.multiclone.app.data.*
import com.multiclone.app.domain.Clone
import com.multiclone.app.ui.*
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private val vm: MultiViewModel by viewModels()
    private val messages = SnackbarHostState()
    private lateinit var biometric: BiometricPrompt
    private val keyguard get() = getSystemService(KeyguardManager::class.java)
    private val appList = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.appListResult(granted)
    }

    private fun openAppListSettings() {
        for (intent in AppListPermissions(this).editors()) {
            try {
                startActivity(intent)
                return
            } catch (_: android.content.ActivityNotFoundException) {
                // A vendor can disable an editor between resolve and launch.
            } catch (_: SecurityException) {
                // Some ROMs enforce system-only access inside the editor.
            }
        }
        vm.notice(R.string.unavailable)
    }

    private val permission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val item = vm.toInstall
        vm.toInstall = null
        if (item != null && packageManager.canRequestPackageInstalls()) vm.install(item)
        else vm.notice(R.string.install_denied)
    }
    private val upgradePermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val request = vm.awaitingPermission
        vm.awaitingPermission = null
        if (request != null && packageManager.canRequestPackageInstalls()) vm.request(request)
        else vm.notice(R.string.install_denied)
    }
    private val picture = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { vm.photo(it) }
    private val legacyPicture = registerForActivityResult(ActivityResultContracts.GetContent()) { vm.photo(it) }
    private val pointExport = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val point = vm.toExportPoint
        vm.toExportPoint = null
        if (point != null && uri != null) vm.writePoint(point,uri)
    }
    private val watcher = PackageWatcher { vm.sourceChanged(it) }

    private val export = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val item = vm.toExport
        vm.toExport = null
        if (result.resultCode == RESULT_OK && item != null) result.data?.data?.let { vm.export(item, it) }
    }
    private val systemUi = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.updateClones()
    }
    private val uninstall = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.afterUninstall(it.resultCode == RESULT_OK)
    }
    private val unlock = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.authResult(it.resultCode == RESULT_OK && keyguard?.isDeviceSecure == true)
    }
    private val notifyPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { vm.notificationResult() }
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) try {
            contentResolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            val dir = DocumentFile.fromTreeUri(this, uri)
            check(dir != null && dir.canWrite() && dir.canRead())
            vm.folder(uri)
        } catch (_: Exception) { vm.notice(R.string.folder_failed) }
    }

    private fun guarded(action: () -> Unit) {
        try { action() } catch (_: Exception) { vm.notice(R.string.unavailable) }
    }

    private fun install(item: Clone) = guarded {
        if (packageManager.canRequestPackageInstalls()) vm.install(item)
        else {
            vm.toInstall = item
            permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
        }
    }

    private fun exportApk(item: Clone) = guarded {
        vm.toExport = item
        export.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (item.parts == 1) "application/vnd.android.package-archive" else "application/zip"
            putExtra(Intent.EXTRA_TITLE, "${item.pkg}_${item.number}.${item.extension}")
        })
    }

    private fun openClone(item: Clone) = guarded {
        val intent = packageManager.getLaunchIntentForPackage(item.pkg)
        if (intent == null) vm.notice(R.string.no_launcher) else startActivity(intent)
    }

    private fun startRemoval(task: Task.Remove) {
        vm.removing = task
        try {
            uninstall.launch(Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.parse("package:${task.item.pkg}"))
                .putExtra(Intent.EXTRA_RETURN_RESULT, true))
        } catch (_: Exception) {
            vm.afterUninstall(false)
            vm.notice(R.string.unavailable)
        }
    }

    private fun askNotifications() = guarded {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
    }

    private fun saved(backup: Backup) {
        banner(getString(R.string.saved_to, backup.path))
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (!nm.areNotificationsEnabled()) return
        val channel = "cache_backups"
        nm.createNotificationChannel(NotificationChannel(channel, getString(R.string.channel), NotificationManager.IMPORTANCE_DEFAULT))
        nm.notify(backup.id.hashCode(), NotificationCompat.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_archive).setContentTitle(getString(R.string.saved))
            .setStyle(NotificationCompat.BigTextStyle().bigText(backup.path)).setContentText(backup.path)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true).build())
    }

    private fun share(backup: Backup) = guarded {
        val intent = Intent(Intent.ACTION_SEND).setType("application/zip")
            .putExtra(Intent.EXTRA_STREAM, backup.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newUri(contentResolver, backup.title, backup.uri)
        startActivity(Intent.createChooser(intent, getString(R.string.share)))
    }

    private fun authenticate(task: Task) {
        try {
            val manager = BiometricManager.from(this)
            // WEAK is a superset of STRONG. This union also works before API 30.
            val any = BIOMETRIC_STRONG or BIOMETRIC_WEAK or DEVICE_CREDENTIAL
            val credential = task is Task.Protection && !task.enable
            val allowed = if (credential && Build.VERSION.SDK_INT >= 30) DEVICE_CREDENTIAL else any
            val result = manager.canAuthenticate(allowed)
            if (keyguard?.isDeviceSecure != true) {
                vm.authResult(false, missingLock = true)
                return
            }
            val subtitle = getString(when (task) {
                is Task.Protection -> R.string.auth_settings
                is Task.Create -> R.string.auth_create
                is Task.Upgrade -> R.string.update_clone
                else -> R.string.auth_remove
            })
            if (Build.VERSION.SDK_INT < 30 && (credential || result != BiometricManager.BIOMETRIC_SUCCESS)) {
                unlock.launch(requireNotNull(keyguard?.createConfirmDeviceCredentialIntent(getString(R.string.auth_title), subtitle)))
            } else if (result == BiometricManager.BIOMETRIC_SUCCESS) {
                biometric.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(getString(R.string.auth_title))
                    .setSubtitle(subtitle).setAllowedAuthenticators(allowed).build())
            } else {
                vm.authResult(false, missingLock = result == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED)
                if (result != BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) vm.notice(R.string.auth_error)
            }
        } catch (_: Exception) {
            vm.authResult(false)
            vm.notice(R.string.auth_error)
        }
    }

    private fun banner(message: String) {
        lifecycleScope.launch { messages.showSnackbar(message) }
    }
    private fun folder() = guarded { picker.launch(vm.screen.value.prefs.folder?.let(Uri::parse)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // The filter contains only system protected package broadcasts.
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(watcher,watcher.filter,Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(watcher,watcher.filter)
        if (intent.action == Tracking.OPEN) vm.openUpdates()
        biometric = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    vm.authResult(keyguard?.isDeviceSecure == true)
                }
                override fun onAuthenticationError(code: Int, message: CharSequence) {
                    vm.authResult(false)
                    if (code != BiometricPrompt.ERROR_USER_CANCELED && code != BiometricPrompt.ERROR_CANCELED &&
                        code != BiometricPrompt.ERROR_NEGATIVE_BUTTON) vm.notice(R.string.auth_error)
                }
            })
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch {
                    InstallReceiver.events.collect { event ->
                        when (event) {
                            is InstallEvent.Confirm -> guarded { systemUi.launch(event.intent) }
                            is InstallEvent.Result -> { vm.notice(event.text); vm.refresh() }
                        }
                    }
                }
                launch {
                    vm.events.collect { e ->
                        when (e) {
                            Effect.RequestAppList -> {
                                try {
                                    appList.launch(AppListPermissions.PERMISSION)
                                } catch (_: RuntimeException) {
                                    vm.appListResult(false)
                                    openAppListSettings()
                                }
                            }
                            Effect.AppListSettings -> openAppListSettings()
                            is Effect.Message -> banner(getString(e.id))
                            is Effect.Auth -> authenticate(e.task)
                            is Effect.Uninstall -> startRemoval(e.task)
                            is Effect.Details -> guarded {
                                systemUi.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${e.item.pkg}")))
                            }
                            is Effect.Saved -> guarded { saved(e.backup) }
                            Effect.PickPhoto -> guarded {
                                if (ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(this@MainActivity))
                                    picture.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                else legacyPicture.launch("image/*")
                            }
                            Effect.Permit -> guarded {
                                upgradePermission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:$packageName")))
                            }
                            is Effect.ExportPoint -> guarded { pointExport.launch("MultiClone_${e.item.pkg}_v${e.item.code}.zip") }
                            Effect.Folder -> folder()
                            Effect.NotificationAccess -> {
                                if (Build.VERSION.SDK_INT >= 33) try {
                                    notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } catch (_: Exception) { vm.notificationResult() }
                                else vm.notificationResult()
                            }
                        }
                    }
                }
            }
        }
        val actions = CloneActions(::install, ::openClone, ::exportApk, ::folder,
            { guarded { systemUi.launch(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } },
            { guarded { systemUi.launch(Intent(Settings.ACTION_SECURITY_SETTINGS)) } }, ::share, ::askNotifications)
        setContent { MultiRoot(vm, actions, messages) }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Tracking.OPEN) vm.openUpdates()
    }

    override fun onDestroy() {
        unregisterReceiver(watcher)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        vm.resume()
    }
}
