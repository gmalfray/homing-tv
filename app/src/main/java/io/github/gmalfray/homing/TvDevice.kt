package io.github.gmalfray.homing

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.provider.Settings

/**
 * Vrai sur une télé, une box ou une clé Android TV. On interroge le système plutôt que la taille de l'écran :
 * un téléphone à l'horizontale ou une tablette sont aussi larges qu'une télé.
 *
 * Builds debug et de mesure seulement (Baseline Profile, `-Phoming.debugSigning`) : l'émulateur a un profil téléphone, on y force le mode par
 * `adb shell settings put global homing_tv 1` (0 pour forcer le téléphone, `delete` pour revenir au système),
 * puis en relançant l'app.
 */
internal fun isTvDevice(context: Context): Boolean {
    if (BuildConfig.DEBUG || BuildConfig.MEASURE) {
        when (runCatching { Settings.Global.getInt(context.contentResolver, "homing_tv", -1) }.getOrDefault(-1)) {
            0 -> return false
            1 -> return true
        }
    }
    val mode = context.getSystemService(UiModeManager::class.java)?.currentModeType
    return mode == Configuration.UI_MODE_TYPE_TELEVISION ||
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
}
