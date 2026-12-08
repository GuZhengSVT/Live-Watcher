package com.guzhengsvt.livewatcher.eink.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.Operation
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.guzhengsvt.livewatcher.eink.core.Station
import java.util.concurrent.TimeUnit

internal class WatchWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val refresh = StationRepository.refresh(applicationContext, force = false)
        val feeds = StationRepository.refreshFeeds(applicationContext, force = false)
        return if (refresh.error != null || refresh.issue != null ||
            feeds.error != null || feeds.issue != null
        ) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "live-watcher-eink-refresh"
        private val networkConstraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        fun schedule(
            context: Context,
            station: Station,
            hasFeeds: Boolean? = null,
            policy: ExistingPeriodicWorkPolicy = ExistingPeriodicWorkPolicy.UPDATE,
        ): Operation {
            val manager = WorkManager.getInstance(context)
            if (station.channels.isEmpty() && hasFeeds == false) {
                return manager.cancelUniqueWork(PERIODIC_WORK_NAME)
            }
            val minutes = if (station.channels.isEmpty()) {
                30L
            } else {
                maxOf(15L, (station.preferences.interval + 59L) / 60L)
            }
            val request = PeriodicWorkRequestBuilder<WatchWorker>(minutes, TimeUnit.MINUTES)
                .setInitialDelay(minutes, TimeUnit.MINUTES)
                .setConstraints(networkConstraints)
                .build()
            return manager.enqueueUniquePeriodicWork(PERIODIC_WORK_NAME, policy, request)
        }
    }
}
