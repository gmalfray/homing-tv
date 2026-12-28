package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.search.FuzzyTitle
import io.github.gmalfray.homing.data.search.RECENT_SEARCHES
import io.github.gmalfray.homing.data.search.SearchVariants
import io.github.gmalfray.homing.data.search.withRecentSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FuzzyTitleTest {
    private fun distance(query: String, title: String) = FuzzyTitle.distance(FuzzyTitle.key(query), FuzzyTitle.key(title))

    @Test
    fun `une orthographe a l'oreille retrouve le titre exact`() {
        assertEquals(0, distance("le chat chap pote", "Le Chat chapeauté"))
        assertEquals(0, distance("billy", "Billie"))
        assertEquals(0, distance("fantome", "Phantom"))
        assertEquals(0, distance("spiderman", "Spider-Man"))
    }

    @Test
    fun `les fautes de frappe courantes sont admises`() {
        listOf(
            "intersteler" to "Interstellar",
            "avatr" to "Avatar",
            "batmna" to "Batman",
            "harry poter" to "Harry Potter à l'école des sorciers",
            "seigneur des aneaux" to "Le Seigneur des anneaux : Les Deux Tours",
            "shreck" to "Shrek",
        ).forEach { (query, title) -> assertNotNull("$query / $title", distance(query, title)) }
    }

    @Test
    fun `un titre sans rapport n'est pas propose`() {
        listOf(
            "le chat chap pote" to "Le Chat du rabbin",
            "billy" to "Kill Bill",
            "avatar" to "Aladdin",
            "dune" to "Lune rouge",
            "dune" to "Dumbo",
            "zzzzz" to "Zorro",
        ).forEach { (query, title) -> assertNull("$query / $title", distance(query, title)) }
    }

    @Test
    fun `les titres dans un autre alphabet ne se confondent pas`() {
        assertNull(distance("君の名は", "千と千尋の神隠し"))
        assertNull(distance("dune", "千と千尋の神隠し"))
    }

    @Test
    fun `les variantes posees a TMDb couvrent les deux exemples`() {
        assertTrue("billie" in SearchVariants.respellings("billy"))
        assertTrue("le chat" in SearchVariants.relaxed("le chat chap pote"))
        assertTrue("avat" in SearchVariants.relaxed("avatr"))
        assertTrue(SearchVariants.relaxed("  ").isEmpty())
    }

    @Test
    fun `une recherche deja faite remonte en tete sans doublon`() {
        assertEquals(listOf("dune", "Billie"), withRecentSearch(listOf("Billie", "Dune"), " dune "))
        assertEquals(listOf("Amelie", "Dune"), withRecentSearch(listOf("Dune", "Amélie"), "Amelie"))
        assertEquals(listOf("Dune"), withRecentSearch(listOf("Dune"), "a"))
        assertEquals(listOf("千と千尋", "君の名は"), withRecentSearch(listOf("君の名は"), "千と千尋"))
    }

    @Test
    fun `l'historique garde les dernieres recherches seulement`() {
        val history = (1..RECENT_SEARCHES + 5).fold(emptyList<String>()) { list, i -> withRecentSearch(list, "film $i") }
        assertEquals(RECENT_SEARCHES, history.size)
        assertEquals("film ${RECENT_SEARCHES + 5}", history.first())
    }
}
