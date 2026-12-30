package com.multiclone.app.data

import com.multiclone.app.R
import com.multiclone.app.updates.UpgradeReceiver
import com.multiclone.app.domain.Issue

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.multiclone.app.domain.Clone
import java.io.File
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

sealed interface InstallEvent {
    data class Confirm(val intent: Intent) : InstallEvent
    data class Result(val text: Int) : InstallEvent
}

class InstallReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION = "com.multiclone.app.INSTALL_STATUS"
        private val inbox = Channel<InstallEvent>(Channel.UNLIMITED)
        val events = inbox.receiveAsFlow()
        fun confirm(intent: Intent) { inbox.trySend(InstallEvent.Confirm(intent)) }
    }

    // Only the foreground Activity opens the OS confirmation, including on Android 14+.
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val event = when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) InstallEvent.Confirm(confirm)
                else InstallEvent.Result(R.string.no_prompt)
            }
            PackageInstaller.STATUS_SUCCESS -> InstallEvent.Result(R.string.installed_ok)
            PackageInstaller.STATUS_FAILURE_ABORTED -> InstallEvent.Result(R.string.install_cancel)
            PackageInstaller.STATUS_FAILURE_STORAGE -> InstallEvent.Result(R.string.no_install_space)
            PackageInstaller.STATUS_FAILURE_BLOCKED -> InstallEvent.Result(R.string.blocked)
            else -> InstallEvent.Result(R.string.rejected)
        }
        inbox.trySend(event)
    }
}

internal fun installPackages(ctx: Context, clone: Clone, files: List<File>, updateId: String? = null,
                             created: (Int) -> Unit = {}, beforeCommit: (Int) -> Unit = {}) {
    if (!ctx.packageManager.canRequestPackageInstalls()) throw Issue(R.string.install_denied)
    val installer = ctx.packageManager.packageInstaller
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
        setAppPackageName(clone.pkg)
        setAppLabel(clone.title)
        setSize(files.sumOf { it.length() })
        if (Build.VERSION.SDK_INT >= 31) {
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
    }
    val id = installer.createSession(params)
    try {
        created(id)
        installer.openSession(id).use { session ->
            files.forEach { file ->
                session.openWrite(file.name, 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out, 128 * 1024) }
                    session.fsync(out)
                }
            }
            val callback = if (updateId == null) Intent(ctx, InstallReceiver::class.java).setAction(InstallReceiver.ACTION)
                else Intent(ctx, UpgradeReceiver::class.java).setAction(updateId).putExtra("updateId",updateId)
            val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val result = PendingIntent.getBroadcast(ctx, id, callback, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
            beforeCommit(id)
            session.commit(result.intentSender)
        }
    } catch (problem: Exception) {
        runCatching { installer.abandonSession(id) }
        throw problem
    }
}
