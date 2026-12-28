package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import io.github.gmalfray.homing.data.tracking.TrackedShow
import io.github.gmalfray.homing.ui.LibraryBadge
import io.github.gmalfray.homing.ui.libraryBadge
import io.github.gmalfray.homing.ui.unverifiedBadge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FollowedBadgeTest {
    @Test
    fun `un titre suivi et introuvable ailleurs porte l'horloge`() {
        assertEquals(LibraryBadge.FOLLOWED, libraryBadge(owned = false, downloadable = false, followed = true))
        assertNull(libraryBadge(owned = false, downloadable = false, followed = false))
    }

    @Test
    fun `la bibliothèque puis l'indexeur passent avant l'horloge`() {
        assertEquals(LibraryBadge.IN_LIBRARY, libraryBadge(owned = true, downloadable = true, followed = true))
        assertEquals(LibraryBadge.DOWNLOAD, libraryBadge(owned = false, downloadable = true, followed = true))
    }

    @Test
    fun `sans vérification sur l'indexeur, l'horloge passe avant la flèche`() {
        assertEquals(LibraryBadge.FOLLOWED, unverifiedBadge(owned = false, indexer = true, followed = true))
        assertEquals(LibraryBadge.DOWNLOAD, unverifiedBadge(owned = false, indexer = true, followed = false))
        assertEquals(LibraryBadge.IN_LIBRARY, unverifiedBadge(owned = true, indexer = true, followed = true))
    }

    @Test
    fun `une vignette retrouve la clé enregistrée au moment du suivi`() {
        val film = TmdbItem(id = 7, title = "Un film", mediaType = "movie")
        val show = TmdbItem(id = 7, name = "Une série", mediaType = "tv")
        assertEquals(TrackedShow.of(film).key, TrackedShow.keyFor(MediaKind.MOVIE, 7))
        assertEquals(TrackedShow.of(show).key, TrackedShow.keyFor(MediaKind.TV, 7))
    }
}
