package io.github.gmalfray.homing.data.cast

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.gmalfray.homing.MainActivity
import io.github.gmalfray.homing.R
import io.github.gmalfray.homing.data.reported

/**
 * Garde Homing éveillé pendant une diffusion, téléphone en veille compris : sans lui, Android figerait l'app, et ni la
 * progression ni l'épisode suivant ne partiraient. Avec Google Cast, les
 * commandes sont dans la notification de Google.
 */
class CastService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    /** Écran éteint, Android bride le Wi-Fi : trop peu pour faire suivre une vidéo à une télé DLNA. */
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        runCatching { ServiceCompat.startForeground(this, NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) }
            .reported("Cast · service").onFailure { stopSelf(); return START_NOT_STICKY }
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "homing:cast").apply {
                setReferenceCounted(false)
            }
        }
        // Repris à chaque vidéo ; la limite évite de vider la batterie si une fin de diffusion passait inaperçue.
        wakeLock?.acquire(AWAKE_MS)
        if (wifiLock == null) {
            @Suppress("DEPRECATION") // Son remplaçant ne sert qu'écran allumé.
            wifiLock = applicationContext.getSystemService(WifiManager::class.java)?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "homing:cast")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        running = true
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        wakeLock?.takeIf { it.isHeld }?.release()
        wifiLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Diffusion sur une télé", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_cast).setContentTitle("Diffusion sur une télé")
            .setContentIntent(open).setOngoing(true).build()
    }

    companion object {
        /** Vrai pendant une diffusion. */
        @Volatile var running = false
            private set

        private const val CHANNEL = "cast"
        private const val NOTIFICATION = 31
        private const val AWAKE_MS = 5 * 60 * 60 * 1000L

        /** Android le refuse à une app en arrière-plan : la diffusion continue alors sans suivi garanti. */
        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, CastService::class.java)) }.reported("Cast · service")
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CastService::class.java))
        }
    }
}
