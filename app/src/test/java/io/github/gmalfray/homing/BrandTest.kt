package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.tmdb.BrandLink
import io.github.gmalfray.homing.data.tmdb.TmdbItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrandTest {
    /** [releases] : pays, type TMDb (3 cinéma, 4 numérique), date et note de chaque sortie. */
    private fun movie(
        companies: List<String> = emptyList(),
        services: List<String> = emptyList(),
        releases: List<Release> = emptyList(),
    ): String? {
        val c = companies.joinToString { """{"name":"$it","logo_path":"/c.png"}""" }
        val s = services.joinToString { """{"provider_name":"$it","logo_path":"/s.png"}""" }
        val r = releases.joinToString {
            """{"iso_3166_1":"${it.country}","release_dates":[{"type":${it.type},"release_date":"${it.date}T00:00:00.000Z","note":"${it.note}"}]}"""
        }
        val item = AppJson.decodeFromString<TmdbItem>(
            """{"id":1,"title":"Film","production_companies":[$c],"release_dates":{"results":[$r]},
                "watch/providers":{"results":{"FR":{"flatrate":[$s]}}}}""",
        )
        return item.brand()?.let { if (it.link == BrandLink.EXCLUSIVE) "Exclu ${it.name}" else it.name }
    }

    private data class Release(val country: String, val type: Int, val date: String, val note: String = "")

    private fun show(vararg networks: String): Pair<BrandLink, String>? {
        val n = networks.joinToString { """{"name":"$it","logo_path":"/n.png"}""" }
        return AppJson.decodeFromString<TmdbItem>("""{"id":1,"name":"Série","networks":[$n]}""").brand()?.let { it.link to it.name }
    }

    @Test
    fun `un vieux film au catalogue de Netflix n'est pas un film Netflix`() {
        assertNull(
            movie(
                listOf("Columbia Pictures"),
                listOf("Netflix", "Netflix Standard with Ads"),
                listOf(Release("US", 3, "2000-12-19"), Release("FR", 3, "2001-02-28")),
            ),
        )
    }

    @Test
    fun `un film produit par la marque garde sa mention`() {
        assertEquals("Netflix", movie(listOf("Autre", "Netflix"), listOf("Netflix")))
        assertEquals("Apple TV+", movie(listOf("Apple Studios")))
        assertNull(movie(listOf("Amazon Studios"), listOf("Netflix")))
    }

    @Test
    fun `un film sorti directement sur le service est une exclusivite`() {
        val releases = listOf(Release("US", 3, "2018-02-23"), Release("FR", 4, "2018-03-12", "Netflix"))
        assertEquals("Exclu Netflix", movie(listOf("Skydance"), listOf("Netflix"), releases))
        assertEquals("Exclu Disney+", movie(listOf("Pixar"), listOf("Disney Plus"), listOf(Release("FR", 4, "2021-06-18", "Disney+"))))
    }

    @Test
    fun `une sortie au cinema apres le service ne retire pas l'exclusivite`() {
        val coda = listOf(Release("FR", 4, "2021-08-13", "Apple TV+"), Release("US", 2, "2021-08-13"))
        assertEquals("Exclu Apple TV+", movie(services = listOf("Apple TV"), releases = coda))
        val reprise = """{"id":1,"title":"Film","release_dates":{"results":[{"iso_3166_1":"FR","release_dates":[
            {"type":4,"release_date":"2021-08-13T00:00:00.000Z","note":"Apple TV+"},
            {"type":2,"release_date":"2022-04-23T00:00:00.000Z"}]}]}}"""
        assertEquals("Apple TV+", AppJson.decodeFromString<TmdbItem>(reprise).brand()?.name)
    }

    @Test
    fun `sans abonnement francais connu, seule une sortie francaise compte`() {
        assertEquals("Exclu Netflix", movie(releases = listOf(Release("FR", 4, "2027-01-15", "Netflix"))))
        assertNull(movie(releases = listOf(Release("US", 4, "2027-01-15", "Netflix"))))
    }

    @Test
    fun `un film sorti au cinema en France, propose ailleurs ou arrive plus tard n'est pas une exclusivite`() {
        val direct = Release("FR", 4, "2018-03-12", "Netflix")
        assertNull(movie(services = listOf("Netflix"), releases = listOf(direct.copy(country = "US"), Release("FR", 3, "2018-02-23"))))
        assertNull(movie(services = listOf("Netflix", "Canal+"), releases = listOf(direct)))
        assertNull(movie(services = listOf("Netflix"), releases = listOf(Release("US", 3, "1998-02-23"), direct)))
        assertNull(movie(services = listOf("Netflix"), releases = listOf(direct.copy(note = ""))))
    }

    @Test
    fun `une chaine revendue par Apple n'est pas Apple TV+`() {
        val releases = listOf(Release("FR", 4, "2023-01-01", "Paramount+"))
        assertEquals("Exclu Paramount+", movie(services = listOf("Paramount Plus Apple TV Channel "), releases = releases))
    }

    @Test
    fun `une serie n'est attribuee qu'a sa seule chaine d'origine`() {
        assertEquals(BrandLink.ORIGINAL to "Netflix", show("Netflix"))
        assertEquals(BrandLink.SHARED to "Netflix", show("FOX", "Netflix"))
        assertNull(show("FOX"))
    }
}
