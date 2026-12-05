package com.example.telegrambackup

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Android নিজে থেকে প্রতি ~১৫ মিনিটে একবার এই Worker চালায় (সিস্টেম ঠিক করে,
 * আমরা শুধু ন্যূনতম ইন্টারভ্যাল বলতে পারি)। এটা চেক করে দেখে ব্যাকআপ সার্ভিসের
 * "হার্টবিট" কতক্ষণ আগে আপডেট হয়েছিল — বেশি দেরি হলে বুঝে নেয় সার্ভিস নিঃশব্দে
 * বন্ধ হয়ে গেছে, এবং সেটাকে আবার চালু করে দেয়।
 */
class ServiceWatchdogWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    companion object {
        const val WORK_NAME = "backup_watchdog"
        const val CHANNEL_ID = "watchdog_channel"
        const val NOTIF_ID = 2002

        // কতক্ষণ হার্টবিট না এলে "বন্ধ হয়ে গেছে" ধরে নেওয়া হবে
        private val STALE_THRESHOLD_MS = TimeUnit.MINUTES.toMillis(20)

        /** ব্যাকআপ চালু করার সময় এই Worker-কেও শিডিউল করে দিতে হয় */
        fun schedule(context: Context) {
            val request = androidx.work.PeriodicWorkRequestBuilder<ServiceWatchdogWorker>(
                15, TimeUnit.MINUTES // WorkManager-এ এটাই সর্বনিম্ন সম্ভব ইন্টারভ্যাল
            ).build()

            androidx.work.WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                androidx.work.ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun cancel(context: Context) {
            androidx.work.WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }

    override fun doWork(): Result {
        val prefs = PrefsManager(applicationContext)

        // ব্যবহারকারী নিজে থেকে "বন্ধ করুন" চাপলে watchdog কিছু করবে না
        if (!prefs.isRunning) return Result.success()

        val elapsed = System.currentTimeMillis() - prefs.lastHeartbeat
        if (elapsed > STALE_THRESHOLD_MS) {
            // সার্ভিস নিঃশব্দে বন্ধ হয়ে গেছে বলে মনে হচ্ছে — আবার চালু করা হচ্ছে
            val serviceIntent = Intent(applicationContext, BackupForegroundService::class.java)
            ContextCompat.startForegroundService(applicationContext, serviceIntent)
            notifyRestarted()
        }

        return Result.success()
    }

    private fun notifyRestarted() {
        val channel = NotificationChannel(
            CHANNEL_ID, "Backup Watchdog", NotificationManager.IMPORTANCE_DEFAULT
        )
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle("Syncora")
            .setContentText("Backup had stopped — restarted automatically")
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setAutoCancel(true)
            .build()

        manager.notify(NOTIF_ID, notification)
    }
}
