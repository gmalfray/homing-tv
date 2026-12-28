package io.github.gmalfray.homing.data.channels

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.gmalfray.homing.HomingApp
import java.util.concurrent.TimeUnit

/** Met à jour la rangée « Continuer à regarder » de l'accueil Android TV, même app fermée. */
class HomeChannelsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? HomingApp ?: return Result.success()
        return try {
            HomeChannels.sync(app)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val PERIODIC = "home-channels"
        private const val ONESHOT = "home-channels-now"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<HomeChannelsWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /** Rafraîchissement immédiat (ouverture de l'app, fin de lecture). */
        fun now(context: Context) {
            val request = OneTimeWorkRequestBuilder<HomeChannelsWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(ONESHOT, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
