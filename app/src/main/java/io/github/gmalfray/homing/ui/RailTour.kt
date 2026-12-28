package io.github.gmalfray.homing.ui

/**
 * Bandes-annonces d'une rangée qui s'enchaînent toutes seules : la sélection passe d'une carte à la suivante, et
 * s'arrête une fois revenue à celle de départ. Sans personne devant la télé, elle s'arrête aussi au bout de
 * [MAX_MS], pour laisser venir l'écran de veille. La télécommande met fin au tour ; le suivant part de la carte choisie.
 */
internal class RailTour(private val startedAt: Long) {
    enum class Move { NEXT, BACK_TO_START, STOP }

    private var moves = 0

    /** Ce que fait la sélection à la fin d'une bande-annonce, dans une rangée de [cards] cartes. */
    fun move(now: Long, cards: Int): Move = when {
        cards < 2 || now - startedAt >= MAX_MS -> Move.STOP
        ++moves >= cards -> Move.BACK_TO_START
        else -> Move.NEXT
    }

    companion object {
        const val MAX_MS = 30 * 60_000L

        /** Temps laissé à l'image fixe entre la fin d'une bande-annonce et le départ vers la carte suivante. */
        const val PAUSE_MS = 1_500L

        /** Temps passé au moins sur une carte sans bande-annonce : plus court, elle semblerait sautée. */
        const val STILL_MS = 5_000L

        /** Attente avant la carte suivante, quand celle-ci est affichée depuis [shownMs] et n'a rien ou plus rien à jouer. */
        fun pauseAfter(shownMs: Long): Long = maxOf(PAUSE_MS, STILL_MS - shownMs)
    }
}
