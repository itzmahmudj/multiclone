package com.multiclone.app.updates

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import com.multiclone.app.MainActivity
import com.multiclone.app.R
import com.multiclone.app.data.LocalCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

object Tracking {
    const val OPEN = "com.multiclone.app.OPEN_UPDATES"
    private const val PERIODIC = "mc-source-versions"
    private const val REPAIR = "mc-reconcile"
    fun schedule(ctx: Context, hours: Int) {
        val work = WorkManager.getInstance(ctx)
        if (hours == 0) { work.cancelUniqueWork(PERIODIC); return }
        val job = PeriodicWorkRequestBuilder<VersionWorker>(hours.toLong(), TimeUnit.HOURS)
            .setInitialDelay(hours.toLong(),TimeUnit.HOURS).build()
        work.enqueueUniquePeriodicWork(PERIODIC,ExistingPeriodicWorkPolicy.UPDATE,job)
    }
    fun reconcile(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniqueWork(REPAIR, ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<VersionWorker>().setInputData(workDataOf("repair" to true)).build())
    }
    fun notify(ctx: Context, count: Int) {
        val manager = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (count == 0) { manager.cancel(3071); return }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val channel = "clone_updates"
        manager.createNotificationChannel(NotificationChannel(channel,ctx.getString(R.string.updates_channel),
            NotificationManager.IMPORTANCE_DEFAULT))
        val intent = Intent(ctx, MainActivity::class.java).setAction(OPEN)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val tap = PendingIntent.getActivity(ctx,3071,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(3071, NotificationCompat.Builder(ctx,channel).setSmallIcon(R.drawable.ic_archive)
            .setContentTitle(ctx.getString(R.string.updates_count,count))
            .setContentText(ctx.getString(R.string.update_notification))
            .setOnlyAlertOnce(true).setAutoCancel(true).setContentIntent(tap)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build())
    }
}

class VersionWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx,params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        val settings = context.getSharedPreferences("ui",0)
        if (!settings.getBoolean("accepted",false)) return@withContext Result.success()
        try {
            Updater(context).recoverAll()
            if (!inputData.getBoolean("repair",false) && settings.getInt("hours",12) != 0) {
                val updates = Packages(context).scan(LocalCatalog(context).clones())
                Tracking.notify(context,updates.size)
            }
            Result.success()
        } catch (_: Exception) { if (runAttemptCount < 3) Result.retry() else Result.failure() }
    }
}

class PackageWatcher(private val changed: (String) -> Unit) : BroadcastReceiver() {
    val filter get() = IntentFilter().apply {
        addAction(Intent.ACTION_PACKAGE_ADDED)
        addAction(Intent.ACTION_PACKAGE_REPLACED)
        addDataScheme("package")
    }
    override fun onReceive(context: Context, intent: Intent) {
        val pkg = intent.data?.schemeSpecificPart ?: return
        if (intent.action == Intent.ACTION_PACKAGE_REPLACED ||
            intent.action == Intent.ACTION_PACKAGE_ADDED && intent.getBooleanExtra(Intent.EXTRA_REPLACING,false))
            changed(pkg)
    }
}
