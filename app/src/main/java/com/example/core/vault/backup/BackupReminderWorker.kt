package com.example.core.vault.backup

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.KeystoneApp
import com.example.MainActivity
import com.example.R
import java.util.concurrent.TimeUnit

/**
 * Local-only weekly WorkManager reminder encouraging users to export an encrypted backup
 * via Storage Access Framework. Uses zero network constraints or calls.
 */
class BackupReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as? KeystoneApp)?.container ?: return Result.success()
        val metadata = container.keyStore.getMetadata()
        if (!metadata.isInitialized) return Result.success()

        val sevenDaysMs = TimeUnit.DAYS.toMillis(7)
        val elapsed = System.currentTimeMillis() - metadata.lastBackupTimestamp
        if (metadata.lastBackupTimestamp == 0L || elapsed >= sevenDaysMs) {
            postLocalReminderNotification()
        }
        return Result.success()
    }

    private fun postLocalReminderNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            applicationContext.getString(R.string.backup_reminder_channel_name),
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)

        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            1001,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(applicationContext.getString(R.string.backup_reminder_title))
            .setContentText(applicationContext.getString(R.string.backup_reminder_body))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        manager.notify(NOTIFICATION_ID, notification)
    }

    companion object {
        private const val WORK_NAME = "keystone_weekly_local_backup_reminder"
        private const val CHANNEL_ID = "keystone_backup_reminders"
        private const val NOTIFICATION_ID = 4201

        fun scheduleWeekly(context: Context) {
            val request = PeriodicWorkRequestBuilder<BackupReminderWorker>(7, TimeUnit.DAYS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
