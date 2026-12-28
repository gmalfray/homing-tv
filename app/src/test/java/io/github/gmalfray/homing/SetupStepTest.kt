package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.SetupStep
import io.github.gmalfray.homing.ui.downloadsSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SetupStepTest {
    @Test
    fun `un appareil déjà relié à Plex ne voit pas l'assistant après la mise à jour`() {
        assertEquals(SetupStep.DONE, SetupStep.read(null, "https://plex.example"))
    }

    @Test
    fun `une installation neuve commence par l'accueil, et reprend où elle s'est arrêtée`() {
        assertEquals(SetupStep.WELCOME, SetupStep.read(null, ""))
        assertEquals(SetupStep.LANGUAGE, SetupStep.read("LANGUAGE", "https://plex.example"))
    }

    @Test
    fun `le téléphone saute l'écran d'accueil, dans les deux sens`() {
        assertEquals(SetupStep.HOME, SetupStep.LANGUAGE.next(isTv = true))
        assertEquals(SetupStep.SUMMARY, SetupStep.LANGUAGE.next(isTv = false))
        assertEquals(SetupStep.LANGUAGE, SetupStep.SUMMARY.previous(isTv = false))
        assertEquals(4, SetupStep.numbered(isTv = true).size)
        assertEquals(3, SetupStep.numbered(isTv = false).size)
    }

    @Test
    fun `rien avant l'accueil, terminé après le récapitulatif`() {
        assertNull(SetupStep.WELCOME.previous(isTv = true))
        assertEquals(SetupStep.DONE, SetupStep.SUMMARY.next(isTv = true))
    }

    @Test
    fun `le récapitulatif dit ce qui manque aux téléchargements`() {
        assertEquals("À régler plus tard, si tu en as besoin", downloadsSummary(AppSettings()))
        assertEquals("Il manque Deluge", downloadsSummary(AppSettings(indexerUrl = "https://x", indexerApiKey = "k")))
        assertEquals("Indexeur et Deluge réglés", downloadsSummary(AppSettings(indexerUrl = "https://x", indexerApiKey = "k", delugeUrl = "https://d")))
    }
}
