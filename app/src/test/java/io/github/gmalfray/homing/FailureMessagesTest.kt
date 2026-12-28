package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.indexer.IndexerException
import io.github.gmalfray.homing.data.plex.PlexGuid
import io.github.gmalfray.homing.data.plex.PlexItem
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.data.tracking.ShowTracker
import io.github.gmalfray.homing.ui.checkSummary
import io.github.gmalfray.homing.ui.inLibrary
import io.github.gmalfray.homing.ui.putBack
import io.github.gmalfray.homing.ui.readable
import io.github.gmalfray.homing.ui.removalFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FailureMessagesTest {
    @Test
    fun `aucun message ne montre de code ni d'adresse`() {
        listOf(
            HttpException(500, "HTTP 500"), HttpException(401, "HTTP 401"), HttpException(404, "HTTP 404"), HttpException(418, "HTTP 418"),
            java.net.ConnectException("Failed to connect to /10.0.0.2:8112"),
            java.net.SocketException("Connection reset by 10.0.0.2"),
            java.io.IOException("unexpected end of stream on http://10.0.0.2:32400/..."),
            kotlinx.serialization.SerializationException("Unexpected JSON token at offset 0"),
            RuntimeException("Attempt to invoke virtual method"),
        ).forEach { error ->
            val text = error.readable()
            assertFalse(text, Regex("\\d|HTTP|Failed|Connection|JSON|Attempt|stream").containsMatchIn(text))
        }
        assertEquals("Clé API refusée par l'indexeur", IndexerException("Clé API refusée par l'indexeur").readable())
    }

    @Test
    fun `un controle du suivi en echec n'annonce pas rien de nouveau`() {
        assertEquals("Contrôle terminé, rien de nouveau.", checkSummary(ShowTracker.Outcome()))
        assertEquals("2 téléchargement(s) lancé(s).", checkSummary(ShowTracker.Outcome(grabbed = 2)))
        val failed = checkSummary(ShowTracker.Outcome(failures = 1, cause = java.net.SocketTimeoutException()))
        assertEquals("Contrôle incomplet. Le serveur ne répond pas.", failed)
        assertFalse("rien de nouveau" in checkSummary(ShowTracker.Outcome(elsewhere = true)))
    }

    @Test
    fun `un titre que Plex n'a pas retire reprend sa place`() {
        val (a, b, c) = listOf("a", "b", "c").map { PlexItem(ratingKey = it, title = it) }
        assertEquals(listOf(a, b, c), listOf(a, c).putBack(b, 1))
        assertEquals("déjà revenu avec un rechargement", listOf(b, a), listOf(b, a).putBack(b, 1))
        assertEquals("rangée raccourcie entre-temps", listOf(a, c), listOf(a).putBack(c, 5))
        assertTrue("progression" in removalFailure(a, HttpException(404, "HTTP 404")))
    }

    @Test
    fun `ce que la bibliotheque possede ne revient pas a telecharger`() {
        val wonka = PlexItem(ratingKey = "1", type = "movie", title = "Wonka", year = 2023, guids = listOf(PlexGuid("tmdb://787699")))
        val pokemon = PlexItem(ratingKey = "2", type = "show", title = "Pokémon", year = 1997)
        val library = listOf(wonka, pokemon)
        assertTrue(inLibrary(TmdbItem(id = 787699, title = "Wonka", mediaType = "movie"), library))
        assertTrue(inLibrary(TmdbItem(id = 60572, name = "Pokemon", firstAirDate = "1997-04-01", mediaType = "tv"), library))
        assertFalse("un homonyme d'une autre année", inLibrary(TmdbItem(id = 5, title = "Wonka", releaseDate = "1990-01-01", mediaType = "movie"), library))
        assertFalse("un film du même nom que la série", inLibrary(TmdbItem(id = 6, title = "Pokémon", releaseDate = "1997-01-01", mediaType = "movie"), library))
    }
}
