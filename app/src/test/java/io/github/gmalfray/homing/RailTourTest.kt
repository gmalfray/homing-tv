package io.github.gmalfray.homing

import io.github.gmalfray.homing.ui.RailTour
import io.github.gmalfray.homing.ui.RailTour.Move
import org.junit.Assert.assertEquals
import org.junit.Test

class RailTourTest {
    @Test fun `fait un seul tour et finit sur la carte de depart`() {
        val tour = RailTour(startedAt = 0)
        assertEquals(listOf(Move.NEXT, Move.NEXT, Move.BACK_TO_START), List(3) { tour.move(now = 1_000, cards = 3) })
    }

    @Test fun `une carte sans bande-annonce reste 5 secondes en tout`() {
        assertEquals(3_500L, RailTour.pauseAfter(shownMs = 1_500))
        assertEquals(RailTour.PAUSE_MS, RailTour.pauseAfter(shownMs = 10_000))
        assertEquals(RailTour.PAUSE_MS, RailTour.pauseAfter(shownMs = 120_000))
    }

    @Test fun `une carte seule ne s'enchaine pas`() {
        assertEquals(Move.STOP, RailTour(startedAt = 0).move(now = 1_000, cards = 1))
    }

    @Test fun `s'arrete au bout d'une demi-heure sans telecommande`() {
        val tour = RailTour(startedAt = 5_000)
        assertEquals(Move.NEXT, tour.move(now = 5_000 + RailTour.MAX_MS - 1, cards = 40))
        assertEquals(Move.STOP, tour.move(now = 5_000 + RailTour.MAX_MS, cards = 40))
    }
}
