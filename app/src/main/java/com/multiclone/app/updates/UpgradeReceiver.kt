@file:Suppress("DEPRECATION")
package com.multiclone.app.updates

import android.content.*
import android.content.pm.PackageInstaller
import com.multiclone.app.data.InstallReceiver
import kotlinx.coroutines.*

class UpgradeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val token = intent.getStringExtra("updateId") ?: return
        val session = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        if (session < 0) return
        val result = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = Journal.open(app)
                val tx = db.get(token)
                if (tx.session != session || tx.phase != com.multiclone.app.domain.Step.INSTALLING) return@launch
                if (result == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                    if (confirm != null) InstallReceiver.confirm(confirm)
                    else db.acknowledge(token,session,false)
                } else db.acknowledge(token,session,result == PackageInstaller.STATUS_SUCCESS)
            } catch (_: Exception) {
                // Recovery also compares the installed package with the exact staged APK set.
                Tracking.reconcile(app)
            } finally { pending.finish() }
            if (result != PackageInstaller.STATUS_PENDING_USER_ACTION) Tracking.reconcile(app)
        }
    }
}
