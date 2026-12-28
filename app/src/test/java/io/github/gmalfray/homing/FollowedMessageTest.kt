package io.github.gmalfray.homing

import io.github.gmalfray.homing.ui.followedMessage
import org.junit.Assert.assertEquals
import org.junit.Test

class FollowedMessageTest {

    @Test
    fun `activer le téléchargement auto annonce ce que Homing va faire`() {
        assertEquals("Homing le téléchargera dès qu'il sera disponible en français.", followedMessage("movie:42"))
        assertEquals("Homing téléchargera les nouveaux épisodes en français.", followedMessage("tmdb:42"))
        assertEquals("Homing téléchargera les nouveaux épisodes en français.", followedMessage("title:la vallée"))
    }
}
