package io.github.gmalfray.homing.data.tracking

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.WorkManager
import io.github.gmalfray.homing.HomingApp
import java.util.concurrent.TimeUnit

/** Contrôle périodique des séries suivies, exécuté par le système même app fermée. */
class SeriesTrackWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? HomingApp ?: return Result.success()
        return try {
            app.tracker.checkAll()
            Result.success()
        } catch (e: Exception) {
            // Réseau capricieux ou seedbox momentanément indisponible : on retentera plus tard.
            Result.retry()
        }
    }

    companion object {
        private const val NAME = "series-track"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<SeriesTrackWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
