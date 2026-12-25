package app.puls3.news.sync

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.puls3.news.data.repository.Puls3Repository
import app.puls3.news.notify.BreakingNotifier
import app.puls3.news.widget.Puls3Widget
import java.util.concurrent.TimeUnit

class SyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repo = Puls3Repository(applicationContext)
        val outcome = repo.syncAll()
        val settings = repo.settingsStore.getSettings()

        if (outcome.newBreaking.isNotEmpty() && settings.breakingEnabled) {
            if (!BreakingNotifier.isInQuietHours(settings.quietStart, settings.quietEnd)) {
                BreakingNotifier.notifyBreaking(applicationContext, outcome.newBreaking)
                repo.markNotified(outcome.newBreaking.map { it.id })
            }
            // If currently in Quiet Hours, keep un-notified so the morning sync notifies them.
        }

        runCatching { Puls3Widget().updateAll(applicationContext) }
        return Result.success()
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "puls3_periodic_sync"

        fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(8, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun enqueueNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<SyncWorker>().build()
            WorkManager.getInstance(context).enqueue(request)
        }
    }
}
