package io.github.pr0zak.avinoxsync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Syncer.run(applicationContext, manual = tags.contains(TAG_NOW))
        runCatching { Updater.dailyCheck(applicationContext) }
        try {
            io.github.pr0zak.avinoxsync.store.Backup.daily(applicationContext)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w("AvinoxSync", "backup failed", e)
        }
        // Always succeed: a missed run (off Wi-Fi, bike away, server
        // offline) is retried by the next periodic run anyway.
        return Result.success()
    }

    companion object {
        private const val NAME = "avinox-sync"
        private const val NOW = "avinox-sync-now"
        private const val TAG_NOW = "sync-now"

        /** One sync as soon as there is a network (the widget's Sync now). */
        fun syncNow(context: Context) {
            // No network needed: rides come over Bluetooth; the upload skips itself offline.
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .addTag(TAG_NOW)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, request)
        }

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build()
                )
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
