package io.github.gmalfray.homing.baselineprofile

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry

/** Paquet de l'app mesurée, transmis par Gradle (il ne change pas selon la variante, mais restons propres). */
val targetPackage: String =
    InstrumentationRegistry.getArguments().getString("targetAppId")?.takeIf { it.isNotBlank() }
        ?: "io.github.gmalfray.homing"

fun MacrobenchmarkScope.launcherIntent(): Intent =
    Intent(Intent.ACTION_MAIN).setComponent(ComponentName(packageName, "$packageName.LauncherActivity"))

fun MacrobenchmarkScope.appIntent(): Intent =
    Intent(Intent.ACTION_MAIN).setComponent(ComponentName(packageName, "$packageName.MainActivity"))

fun MacrobenchmarkScope.deepLink(uri: String): Intent =
    Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(packageName)

/** Laisse le premier contenu arriver (Plex, TMDb) et l'ident de démarrage s'effacer. */
fun MacrobenchmarkScope.settle(ms: Long = 5_000) {
    device.waitForIdle()
    Thread.sleep(ms)
}

/**
 * Parcourt les rangées à la télécommande : descend de rangée en rangée et fait défiler chacune vers la
 * droite, ce qui compose les cartes, charge les images et anime le focus, comme un vrai usage.
 * Ne valide jamais (OK) : une carte « Reprendre » lancerait la lecture.
 */
fun MacrobenchmarkScope.browseRows(rows: Int = 5, steps: Int = 6) {
    repeat(rows) {
        device.pressDPadDown()
        Thread.sleep(800)
        repeat(steps) {
            device.pressDPadRight()
            Thread.sleep(250)
        }
        repeat(steps) {
            device.pressDPadLeft()
            Thread.sleep(150)
        }
    }
    repeat(rows) {
        device.pressDPadUp()
        Thread.sleep(400)
    }
}
