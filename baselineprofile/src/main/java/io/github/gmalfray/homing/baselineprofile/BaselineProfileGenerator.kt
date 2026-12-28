package io.github.gmalfray.homing.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Enregistre le code parcouru au démarrage et dans les écrans les plus fréquents, pour qu'il soit
 * pré-compilé à l'installation au lieu d'être interprété puis compilé à la volée sur la box.
 * Le résultat va dans app/src/release/generated/baselineProfiles.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = targetPackage, includeInStartupProfile = true) {
        // Accueil launcher : le premier écran vu à chaque allumage de la box.
        startActivityAndWait(launcherIntent())
        settle()
        browseRows()

        // L'app : accueil Plex et ses rangées.
        startActivityAndWait(appIntent())
        settle()
        browseRows()

        // Une fiche TMDb (Découvrir), qui partage l'essentiel de la mise en page des fiches.
        startActivityAndWait(deepLink("homing://open/discover/movie/27205"))
        settle(4_000)
        repeat(4) {
            device.pressDPadDown()
            Thread.sleep(600)
        }
        device.pressBack()
        settle(1_000)
    }
}
