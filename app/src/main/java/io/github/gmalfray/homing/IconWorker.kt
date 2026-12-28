package io.github.gmalfray.homing

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.gmalfray.homing.data.cast.CastService
import java.util.concurrent.TimeUnit

/**
 * Met l'icône du jour, même app fermée. Android ferme une app ouverte par une icône qu'on retire : tant que Homing
 * est affiché, ou diffuse sur une télé, le changement est remis à plus tard.
 */
class IconWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? HomingApp ?: return Result.success()
        val festivity = app.festiveToday()?.festivity
        val icon = AppIcon(app)
        if (icon.shows(festivity)) return Result.success()
        if (app.appShown || CastService.running) return Result.retry()
        icon.show(festivity)
        return Result.success()
    }

    companion object {
        private const val PERIODIC = "app-icon"
        private const val ONESHOT = "app-icon-now"

        /** Plusieurs passages par jour, pour suivre le changement de date sans que Homing soit ouvert. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<IconWorker>(3, TimeUnit.HOURS)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        private const val LEFT_SECONDS = 20L

        /** L'app vient de quitter l'écran : si l'icône doit changer, c'est fait peu après, sauf retour immédiat. */
        suspend fun onLeave(app: HomingApp) {
            if (!AppIcon(app).shows(app.festiveToday()?.festivity)) now(app, LEFT_SECONDS)
        }

        /** Au plus tôt : démarrage de Homing, décors coupés ou remis. */
        fun now(context: Context, delaySeconds: Long = 0) {
            val request = OneTimeWorkRequestBuilder<IconWorker>()
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniqueWork(ONESHOT, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
