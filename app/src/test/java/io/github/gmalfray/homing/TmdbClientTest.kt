package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.tmdb.Trailer
import io.github.gmalfray.homing.data.tmdb.YoutubeTrailers
import io.github.gmalfray.homing.data.tmdb.BlurryTrailers
import io.github.gmalfray.homing.data.tmdb.MediaKind
import io.github.gmalfray.homing.data.tmdb.TitleLogo
import io.github.gmalfray.homing.data.tmdb.TmdbClient
import io.github.gmalfray.homing.data.tmdb.TmdbException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbClientTest {
    private fun client(server: MockWebServer, key: String = "k") =
        TmdbClient(OkHttpClient(), server.url("/").toString().trimEnd('/')) { AppSettings(tmdbApiKey = key) }

    @Test
    fun `les nouveautes demandent un tri par note et ignorent les sans-affiche`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """{"results":[
                        {"id":1,"title":"Bien noté","vote_average":8.2,"vote_count":900,"poster_path":"/a.jpg","release_date":"2026-10-01"},
                        {"id":2,"title":"Sans affiche","vote_average":7.5,"vote_count":400,"release_date":"2026-09-01"}
                    ]}""",
                ),
            )
            // newReleases agrège 3 pages ; les deux suivantes sont vides.
            server.enqueue(MockResponse().setBody("""{"results":[]}"""))
            server.enqueue(MockResponse().setBody("""{"results":[]}"""))
            val movies = client(server).newReleases(MediaKind.MOVIE)
            assertEquals(listOf(1), movies.map { it.id })
            assertEquals("Bien noté", movies[0].displayTitle)
            assertEquals(2026, movies[0].year)
            assertEquals(8.2, movies[0].rating!!, 0.001)

            val url = server.takeRequest().requestUrl!!
            assertEquals("/discover/movie", url.encodedPath)
            assertEquals("k", url.queryParameter("api_key"))
            assertEquals("fr-FR", url.queryParameter("language"))
            assertEquals("vote_average.desc", url.queryParameter("sort_by"))
            assertEquals("200", url.queryParameter("vote_count.gte"))
            assertTrue(url.queryParameter("primary_release_date.lte")!!.isNotBlank())
        }
    }

    @Test
    fun `un logo-titre depose en svg est demande en png`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"logos":[{"file_path":"/en.png","iso_639_1":"en","vote_average":9.0},{"file_path":"/fr.svg","iso_639_1":"fr"}]}"""))
            server.enqueue(MockResponse().setBody("""{"logos":[{"file_path":"/fr.png","iso_639_1":"fr"}]}"""))
            assertEquals("https://image.tmdb.org/t/p/w500/fr.png", client(server).titleLogo(MediaKind.MOVIE, 1))
            assertEquals("https://image.tmdb.org/t/p/w500/fr.png", client(server).titleLogo(MediaKind.MOVIE, 2))
        }
    }

    private fun logoOf(images: String, translations: String? = null, kind: MediaKind = MediaKind.MOVIE): String? {
        var found: String? = null
        runTest {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setBody("""{"logos":[$images]}"""))
                translations?.let { server.enqueue(MockResponse().setBody("""{"translations":[$it]}""")) }
                found = client(server).titleLogo(kind, 1)?.substringAfterLast('/')
                assertEquals(if (translations == null) 1 else 2, server.requestCount)
            }
        }
        return found
    }

    private val quebecLogo = """{"file_path":"/ca.png","iso_639_1":"fr","iso_3166_1":"CA","vote_average":9.0}"""
    private val englishLogo = """{"file_path":"/en.png","iso_639_1":"en","iso_3166_1":"US","vote_average":5.0}"""

    @Test
    fun `le logo de France passe avant le logo quebecois, quels que soient l'ordre et la note`() {
        val france = """{"file_path":"/fr.png","iso_639_1":"fr","iso_3166_1":"FR"}"""
        assertEquals("fr.png", logoOf("$quebecLogo,$france,$englishLogo"))
        assertEquals("fr.png", logoOf("$france,$quebecLogo"))
    }

    @Test
    fun `un logo au titre quebecois est ecarte, meme sans logo de France`() {
        val titles = """{"iso_639_1":"fr","iso_3166_1":"FR","data":{"title":"Last Christmas"}},
            {"iso_639_1":"fr","iso_3166_1":"CA","data":{"title":"Noël dernier"}}"""
        assertEquals("en.png", logoOf("$quebecLogo,$englishLogo", titles))
        assertNull(logoOf(quebecLogo, titles))
        // Titre québécois inconnu de TMDb : dans le doute, on l'écarte aussi.
        assertEquals("en.png", logoOf("$quebecLogo,$englishLogo", """{"iso_639_1":"fr","iso_3166_1":"FR","data":{"title":"Last Christmas"}}"""))
    }

    @Test
    fun `un logo quebecois sert si le titre est le meme qu'en France`() {
        assertEquals(
            "ca.png",
            logoOf(
                "$quebecLogo,$englishLogo",
                """{"iso_639_1":"fr","iso_3166_1":"FR","data":{"name":"La Série"}},{"iso_639_1":"fr","iso_3166_1":"CA","data":{"name":"La série"}}""",
                MediaKind.TV,
            ),
        )
    }

    // Temps réel : l'horloge simulée de runTest ferait expirer le délai de vérification avant la réponse.
    private fun plexLogoAfterCheck(vararg answers: String): String? {
        var found: String? = null
        runBlocking {
            MockWebServer().use { server ->
                answers.forEach { server.enqueue(MockResponse().setBody(it)) }
                found = client(server).frenchLogo(MediaKind.MOVIE, 1, "plex.png")
                    .let { it.url?.substringAfterLast('/') + if (it.checked) "" else " ?" }
            }
        }
        return found
    }

    @Test
    fun `le logo de Plex cede la place quand le film a un logo au titre quebecois`() {
        val images = """{"logos":[$quebecLogo,{"file_path":"/fr.png","iso_639_1":"fr","iso_3166_1":"FR"}]}"""
        fun titles(quebec: String) = """{"translations":[{"iso_639_1":"fr","iso_3166_1":"FR","data":{"title":"L'Homme à la hotte"}},
            {"iso_639_1":"fr","iso_3166_1":"CA","data":{"title":"$quebec"}}]}"""
        assertEquals("fr.png", plexLogoAfterCheck(images, titles("Opération Sac de Noël"), images))
        assertEquals("plex.png", plexLogoAfterCheck(images, titles("L'Homme à la hotte")))
        assertEquals("plex.png", plexLogoAfterCheck("""{"logos":[$englishLogo]}"""))
        // TMDb illisible : rien ne prouve que le logo de Plex est le mauvais.
        assertEquals("plex.png ?", plexLogoAfterCheck("panne"))
    }

    @Test
    fun `TMDb muet, le logo de Plex s'affiche sans attendre la fin de la requete`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val start = System.nanoTime()
            assertEquals(TitleLogo("plex.png", checked = false), client(server).frenchLogo(MediaKind.MOVIE, 1, "plex.png"))
            val seconds = (System.nanoTime() - start) / 1e9
            assertTrue("attente de $seconds s", seconds < 5)
        }
    }

    @Test
    fun `la duree vient du film, ou d'un episode de la serie`() = runTest {
        MockWebServer().use { server ->
            listOf(
                """{"id":1,"title":"Film","runtime":112}""",
                """{"id":2,"title":"Film sans durée","runtime":0}""",
                """{"id":3,"name":"Série","episode_run_time":[45],"last_episode_to_air":{"runtime":80}}""",
                """{"id":4,"name":"Série récente","episode_run_time":[],"last_episode_to_air":{"runtime":52}}""",
            ).forEach { server.enqueue(MockResponse().setBody(it)) }
            val tmdb = client(server)
            assertEquals(112, tmdb.detail(MediaKind.MOVIE, 1).minutes)
            assertNull(tmdb.detail(MediaKind.MOVIE, 2).minutes)
            assertEquals(45, tmdb.detail(MediaKind.TV, 3).minutes)
            assertEquals(52, tmdb.detail(MediaKind.TV, 4).minutes)
        }
    }

    @Test
    fun `une note sans vote ne compte pas`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"results":[{"id":9,"name":"Série neuve","vote_average":0.0,"vote_count":0,"poster_path":"/p.jpg","first_air_date":"2026-11-02"}]}"""))
            server.enqueue(MockResponse().setBody("""{"results":[]}"""))
            server.enqueue(MockResponse().setBody("""{"results":[]}"""))
            val shows = client(server).newReleases(MediaKind.TV)
            assertEquals("Série neuve", shows[0].displayTitle)
            assertNull(shows[0].rating)
            assertEquals("/discover/tv", server.takeRequest().requestUrl!!.encodedPath)
        }
    }

    @Test
    fun `la bande-annonce retenue est une bande-annonce officielle en francais`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """{"results":[
                        {"key":"EN111","site":"YouTube","type":"Trailer","official":true,"iso_639_1":"en"},
                        {"key":"FRTEASER","site":"YouTube","type":"Teaser","official":true,"iso_639_1":"fr"},
                        {"key":"FRFAN","site":"YouTube","type":"Trailer","official":false,"iso_639_1":"fr"},
                        {"key":"FROFF","site":"YouTube","type":"Trailer","official":true,"iso_639_1":"fr"},
                        {"key":"FRVIMEO","site":"Vimeo","type":"Trailer","official":true,"iso_639_1":"fr"}
                    ]}""",
                ),
            )
            val key = client(server).trailer(MediaKind.MOVIE, 42)?.key
            assertEquals("FROFF", key)
            val url = server.takeRequest().requestUrl!!
            assertEquals("/movie/42/videos", url.encodedPath)
            assertEquals("fr-FR", url.queryParameter("language"))
        }
    }

    @Test
    fun `sans version francaise nette, la version anglaise en HD, dans la meme requete`() = runTest {
        fun video(key: String, language: String, size: Int, type: String = "Trailer", name: String = "Trailer") =
            """{"key":"$key","name":"$name","site":"YouTube","type":"$type","official":true,"iso_639_1":"$language","size":$size}"""
        suspend fun picked(vararg videos: String) = MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"results":[${videos.joinToString(",")}]}"""))
            client(server).trailer(MediaKind.TV, 7).also {
                assertEquals(1, server.requestCount)
                assertEquals("fr,en", server.takeRequest().requestUrl!!.queryParameter("include_video_language"))
            }
        }
        val english = Trailer("EN", teaser = false, english = true)
        assertEquals(english, picked(video("CLIP", "en", 1080, name = "Official Sizzle"), video("TEASER", "en", 1080, "Teaser"), video("EN", "en", 1080)))
        assertEquals(english, picked(video("FLOUE", "fr", 480), video("EN", "en", 1080)))
        assertEquals("NETTE", picked(video("NETTE", "fr", 720), video("EN", "en", 2160))?.key)
        assertEquals("TEASER", picked(video("TEASER", "fr", 1080, "Teaser"), video("EN", "en", 1080))?.key)
        assertEquals("FLOUE", picked(video("FLOUE", "fr", 360), video("EN", "en", 480))?.key)
        assertNull(picked(video("EN", "en", 480)))
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"results":[]}"""))
            assertNull(client(server).trailer(MediaKind.TV, 7))
        }
    }

    @Test
    fun `une VOST classee en francais est ecartee`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """{"results":[
                        {"key":"VOST","name":"Bande-annonce VOSTFR","site":"YouTube","type":"Trailer","official":true,"iso_639_1":"fr","iso_3166_1":"FR"},
                        {"key":"ST","name":"Bande-annonce sous-titrée","site":"YouTube","type":"Trailer","official":true,"iso_639_1":"fr","iso_3166_1":"FR"},
                        {"key":"VO","name":"Bande-annonce VO","site":"YouTube","type":"Trailer","official":true,"iso_639_1":"fr","iso_3166_1":"FR"}
                    ]}""",
                ),
            )
            assertNull(client(server).trailer(MediaKind.TV, 7)?.key)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun `la VF est preferee a la VOST`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """{"results":[
                        {"key":"VOST","name":"Bande-annonce officielle [VOST]","site":"YouTube","type":"Trailer","official":true,"iso_639_1":"fr","iso_3166_1":"FR"},
                        {"key":"VF","name":"Bande-annonce officielle [VF]","site":"YouTube","type":"Trailer","official":false,"iso_639_1":"fr","iso_3166_1":"FR"}
                    ]}""",
                ),
            )
            assertEquals("VF", client(server).trailer(MediaKind.TV, 7)?.key)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun `un extrait en francais n'est pas une bande-annonce`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """{"results":[
                        {"key":"CLIP","name":"Extrait","site":"YouTube","type":"Clip","official":true,"iso_639_1":"fr","iso_3166_1":"FR"},
                        {"key":"MAKING","name":"Making-of","site":"YouTube","type":"Featurette","official":true,"iso_639_1":"fr","iso_3166_1":"FR"}
                    ]}""",
                ),
            )
            assertNull(client(server).trailer(MediaKind.TV, 7)?.key)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun `la version de France passe avant la quebecoise`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """{"results":[
                        {"key":"QC","name":"Bande-annonce","site":"YouTube","type":"Trailer","official":true,"iso_639_1":"fr","iso_3166_1":"CA"},
                        {"key":"FR","name":"Bande-annonce","site":"YouTube","type":"Trailer","official":false,"iso_639_1":"fr","iso_3166_1":"FR"}
                    ]}""",
                ),
            )
            assertEquals("FR", client(server).trailer(MediaKind.TV, 7)?.key)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun `a choix egal, la bande-annonce la plus nette est preferee, sans courir apres la 4K`() = runTest {
        fun video(key: String, size: Int, official: Boolean, type: String = "Trailer") =
            """{"key":"$key","site":"YouTube","type":"$type","official":$official,"iso_639_1":"fr","size":$size}"""
        suspend fun picked(vararg videos: String) = MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"results":[${videos.joinToString(",")}]}"""))
            client(server).trailer(MediaKind.MOVIE, 7)?.key
        }
        assertEquals("NETTE", picked(video("FLOUE", 480, true), video("NETTE", 1080, false)))
        assertEquals("OFF", picked(video("FAN", 1080, false), video("OFF", 720, true)))
        assertEquals("FHD", picked(video("HD", 720, true), video("FHD", 1080, true), video("UHD", 2160, true)))
        assertEquals("BA", picked(video("TEASER", 1080, true, "Teaser"), video("BA", 480, true)))
    }

    @Test
    fun `une bande-annonce que le lecteur voit floue laisse la place a la suivante, pour de bon`() = runTest {
        fun video(key: String, language: String = "fr") = """{"key":"$key","site":"YouTube","type":"Trailer","official":true,"iso_639_1":"$language","size":1080}"""
        val file = java.io.File.createTempFile("blurry", ".txt")
        MockWebServer().use { server ->
            serve(server, mapOf("/movie/7/videos" to """{"results":[${video("J15")},${video("VF")},${video("EN", "en")}]}"""))
            fun client() = TmdbClient(OkHttpClient(), server.url("/").toString().trimEnd('/'), blurry = BlurryTrailers(file)) { AppSettings(tmdbApiKey = "k") }
            val client = client()
            assertEquals("J15", client.trailer(MediaKind.MOVIE, 7)?.key)
            assertEquals("VF", client.insteadOf("J15")?.key)
            assertEquals("VF", client.trailer(MediaKind.MOVIE, 7)?.key)
            // Après un redémarrage, plus besoin du lecteur pour le savoir.
            val later = client()
            assertEquals("VF", later.trailer(MediaKind.MOVIE, 7)?.key)
            assertEquals("EN", later.insteadOf("VF")?.key)
            // Tout est flou : la première VF revient, et on la garde sans rien redemander.
            assertEquals("J15", later.insteadOf("EN")?.key)
            val requests = server.requestCount
            assertNull(later.insteadOf("J15"))
            assertEquals(requests, server.requestCount)
        }
        file.delete()
    }

    @Test
    fun `une video classee en francais sans que son nom le dise laisse passer une vraie VF de YouTube`() = runTest {
        fun video(key: String, name: String) = """{"key":"$key","name":"$name","site":"YouTube","type":"Trailer","iso_639_1":"fr","size":1080}"""
        val found = """{"videoRenderer":{"videoId":"VF","title":{"simpleText":"Coyote vs Acme Bande Annonce VF (2026)"},"lengthText":{"simpleText":"2:06"}}}"""
        suspend fun picked(youtube: String, vararg videos: String) = MockWebServer().use { server ->
            serve(server, mapOf(
                "/movie/7/videos" to """{"results":[${videos.joinToString(",")}]}""",
                "/movie/7" to """{"id":7,"title":"Coyote vs. Acme","release_date":"2026-08-28"}""",
                "/youtubei/v1/search" to youtube,
                "/oembed" to "{}",
            ))
            val url = server.url("/").toString().trimEnd('/')
            val client = TmdbClient(OkHttpClient(), url, youtube = YoutubeTrailers(OkHttpClient(), url)) { AppSettings(tmdbApiKey = "k") }
            client.trailer(MediaKind.MOVIE, 7)?.key to server.requestCount
        }
        val english = video("EN", "Coyote vs. Acme Official Final Trailer")
        assertEquals("VF", picked(found, english).first)
        assertEquals("VF", picked(found, video("EN", "Regardez les premières minutes du film !")).first)
        // Rien sur YouTube : elle reste la meilleure.
        assertEquals("EN", picked("{}", english).first)
        // Une vidéo au nom français suffit, sans rien demander à YouTube.
        assertEquals("BA" to 1, picked(found, english, video("BA", "Official Trailer [VF]")))
        assertEquals("BA" to 1, picked(found, video("BA", "Trailer officiel")))
    }

    @Test
    fun `un teaser range en bande-annonce reste un teaser`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"results":[{"key":"T","name":"Bande-annonce teaser [VF]","site":"YouTube","type":"Trailer","official":true,"iso_639_1":"fr"}]}"""))
            assertEquals(Trailer("T", teaser = true), client(server).trailer(MediaKind.MOVIE, 7))
        }
    }

    @Test
    fun `aucune video du tout renvoie rien`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"results":[]}"""))
            assertNull(client(server).trailer(MediaKind.TV, 7)?.key)
        }
    }

    @Test
    fun `une fiche connue sans bande-annonce francaise n'en emprunte pas a un autre titre`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"results":[]}"""))
            assertNull(client(server).trailer(MediaKind.MOVIE, "Matrix", 1999, 603)?.key)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun `par titre, seules les fiches du meme nom sont essayees`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"results":[{"id":1,"title":"Matrix"},{"id":2,"title":"Matrix Reloaded"}]}"""))
            server.enqueue(MockResponse().setBody("""{"results":[]}"""))
            assertNull(client(server).trailer(MediaKind.MOVIE, "Matrix", null, null)?.key)
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun `par titre, la bande-annonce passe par la recherche`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"results":[{"id":603,"title":"Matrix"}]}"""))
            server.enqueue(MockResponse().setBody("""{"results":[{"key":"FRK","site":"YouTube","type":"Trailer","official":true,"iso_639_1":"fr"}]}"""))
            val key = client(server).trailer(MediaKind.MOVIE, "Matrix", 1999, null)?.key
            assertEquals("FRK", key)
            val search = server.takeRequest().requestUrl!!
            assertEquals("/search/movie", search.encodedPath)
            assertEquals("Matrix", search.queryParameter("query"))
            assertEquals("1999", search.queryParameter("year"))
            assertEquals("/movie/603/videos", server.takeRequest().requestUrl!!.encodedPath)
        }
    }

    @Test
    fun `une cle refusee est signalee`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(401).setBody("""{"status_message":"invalid"}"""))
            assertTrue(runCatching { client(server).newReleases(MediaKind.MOVIE) }.exceptionOrNull() is TmdbException)
        }
    }

    @Test
    fun `sans cle configuree aucune requete n'est faite`() = runTest {
        MockWebServer().use { server ->
            val c = TmdbClient(OkHttpClient(), server.url("/").toString().trimEnd('/')) { AppSettings() }
            assertTrue(runCatching { c.newReleases(MediaKind.MOVIE) }.exceptionOrNull() is TmdbException)
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `a la tele, un film se reconnait a son nom et a son annee`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"results":[
                {"id":1,"title":"Le Grand Bleu !","release_date":"1988-05-11"},
                {"id":2,"title":"Le Grand Bleu","release_date":"2020-01-01"},
                {"id":3,"title":"Le Grand Bleu 2","release_date":"1988-01-01"}]}"""))
            server.enqueue(MockResponse().setBody("""{"results":[{"key":"FRK","site":"YouTube","type":"Trailer","official":true,"iso_639_1":"fr"}]}"""))
            assertEquals("FRK", client(server).broadcastTrailer(MediaKind.MOVIE, "Le grand bleu", 1987)?.key)
            server.takeRequest()
            assertEquals("/movie/1/videos", server.takeRequest().requestUrl!!.encodedPath)
        }
    }

    @Test
    fun `a la tele, pas de bande-annonce au hasard`() = runTest {
        MockWebServer().use { server ->
            // Nom approchant.
            server.enqueue(MockResponse().setBody("""{"results":[{"id":1,"title":"Meurtres à Colmar"}]}"""))
            assertNull(client(server).broadcastTrailer(MediaKind.MOVIE, "Meurtres à Grasse", null)?.key)
            // Deux séries du même nom.
            server.enqueue(MockResponse().setBody("""{"results":[{"id":1,"name":"Charmed"},{"id":2,"name":"Charmed"}]}"""))
            assertNull(client(server).broadcastTrailer(MediaKind.TV, "Charmed", 2018)?.key)
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun `a la tele, un homonyme bien plus connu l'emporte`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"results":[{"id":1,"name":"NCIS","popularity":2.0},
                {"id":4614,"name":"NCIS : Enquêtes spéciales","original_name":"NCIS","popularity":300.0}]}"""))
            server.enqueue(MockResponse().setBody("""{"results":[{"key":"FRK","site":"YouTube","type":"Trailer","official":true,"iso_639_1":"fr"}]}"""))
            assertEquals("FRK", client(server).broadcastTrailer(MediaKind.TV, "NCIS", 2019)?.key)
            server.takeRequest()
            assertEquals("/tv/4614/videos", server.takeRequest().requestUrl!!.encodedPath)
        }
    }

    @Test
    fun `un extrait ou un resume range en bande-annonce est ecarte`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"results":[
                {"key":"A","name":"Peter se fait mordre par une araignée CLIP HD","site":"YouTube","type":"Trailer","official":true,"iso_639_1":"fr"},
                {"key":"B","name":"Le résumé du lundi 17 juillet","site":"YouTube","type":"Trailer","official":true,"iso_639_1":"fr"}]}"""))
            assertNull(client(server).trailer(MediaKind.MOVIE, 557)?.key)
        }
    }

    /** Répond selon le chemin : la saga et les recommandations sont demandées en parallèle. */
    private fun serve(server: MockWebServer, bodies: Map<String, String>) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                bodies[request.requestUrl!!.encodedPath]?.let { MockResponse().setBody(it) } ?: MockResponse().setResponseCode(404)
        }
    }

    private val recommended = """{"results":[{"id":50,"title":"Autre","poster_path":"/p.jpg","release_date":"2020-01-01"},
        {"id":3,"title":"Trois","poster_path":"/p.jpg","release_date":"2007-01-01"},{"id":51,"title":"Sans affiche"},
        {"id":40,"title":"Ancien","poster_path":"/p.jpg","release_date":"1990-01-01"}]}"""

    @Test
    fun `les films de la saga passent devant, dans l'ordre de sortie`() = runTest {
        MockWebServer().use { server ->
            serve(server, mapOf(
                "/movie/2" to """{"id":2,"title":"Deux","belongs_to_collection":{"id":9,"name":"Saga"}}""",
                "/collection/9" to """{"id":9,"parts":[{"id":5,"title":"Annoncé","poster_path":"/p.jpg","release_date":""},
                    {"id":3,"title":"Trois","poster_path":"/p.jpg","release_date":"2007-01-01"},
                    {"id":2,"title":"Deux","poster_path":"/p.jpg","release_date":"2004-01-01"},
                    {"id":1,"title":"Un","poster_path":"/p.jpg","release_date":"2002-01-01"}]}""",
                "/movie/2/recommendations" to recommended,
            ))
            assertEquals(listOf(1, 3, 5, 50, 40), client(server).related(MediaKind.MOVIE, 2).map { it.id })
        }
    }

    @Test
    fun `sans saga lisible, l'ordre de TMDb est garde`() = runTest {
        MockWebServer().use { server ->
            serve(server, mapOf(
                "/movie/2" to """{"id":2,"belongs_to_collection":{"id":9}}""",
                "/movie/7" to """{"id":7,"belongs_to_collection":null}""",
                "/movie/2/recommendations" to recommended,
                "/movie/7/recommendations" to recommended,
                "/tv/2/recommendations" to recommended,
            ))
            val tmdb = client(server)
            assertEquals(listOf(50, 3, 40), tmdb.related(MediaKind.MOVIE, 2).map { it.id })
            assertEquals(listOf(50, 3, 40), tmdb.related(MediaKind.MOVIE, 7).map { it.id })
            assertEquals(listOf(50, 3, 40), tmdb.related(MediaKind.TV, 2).map { it.id })
        }
    }
}
