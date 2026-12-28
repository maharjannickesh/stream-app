package com.nickesh.streamapp.data

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

class TmdbClientTest {
    private val server = MockWebServer()
    private lateinit var client: TmdbClient

    @Before
    fun setUp() {
        server.start()
        client = TmdbClient(OkHttpClient(), "test-key", server.url("/3/").toString())
    }

    @After
    fun tearDown() = server.shutdown()

    private fun fixture(name: String) =
        javaClass.getResource("/tmdb/$name")!!.readText()

    private fun enqueue(name: String) = server.enqueue(MockResponse().setBody(fixture(name)))

    @Test
    fun trendingToday_dropsPeople_andMapsFields() = runTest {
        enqueue("trending.json")

        val items = client.trendingToday()

        assertEquals(2, items.size)
        val movie = items[0]
        assertEquals(693134, movie.tmdbId)
        assertEquals(Kind.MOVIE, movie.kind)
        assertEquals("Dune: Part Two", movie.title)
        assertEquals("2024", movie.year)
        assertEquals("Overview of Dune: Part Two.", movie.overview)
        assertEquals(8.2, movie.rating!!, 0.001)
        assertEquals(listOf("Science Fiction", "Adventure"), movie.genres)
        assertEquals("https://image.tmdb.org/t/p/w342/poster693134.jpg", movie.posterUrl)
        assertEquals("https://image.tmdb.org/t/p/w1280/backdrop693134.jpg", movie.backdropUrl)
        val show = items[1]
        assertEquals(Kind.SERIES, show.kind)
        assertEquals("The Last of Us", show.title)
        assertEquals("2023", show.year)
        assertEquals(listOf("Drama", "Sci-Fi & Fantasy"), show.genres)
        assertEquals("/3/trending/all/day?api_key=test-key", server.takeRequest().path)
    }

    @Test
    fun nullArtwork_andEmptyOverview_parseToNulls() = runTest {
        enqueue("trending_sparse.json")

        val item = client.trendingToday().single()

        assertNull(item.posterUrl)
        assertNull(item.backdropUrl)
        assertNull(item.overview)
        assertNull(item.year)
        assertNull(item.rating)
    }

    @Test
    fun popular_interleavesMoviesAndShows_keepingTheLongerTail() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when (request.requestUrl!!.encodedPath) {
                "/3/movie/popular" -> MockResponse().setBody(fixture("popular_movie.json"))
                "/3/tv/popular" -> MockResponse().setBody(fixture("popular_tv.json"))
                else -> MockResponse().setResponseCode(404)
            }
        }

        val items = client.popular()

        assertEquals(listOf("Movie One", "Show One", "Movie Two", "Movie Three"), items.map { it.title })
        assertEquals(listOf(Kind.MOVIE, Kind.SERIES, Kind.MOVIE, Kind.MOVIE), items.map { it.kind })
    }

    @Test
    fun details_picksYoutubeTrailer_andCapsCastAt12() = runTest {
        enqueue("details_movie.json")

        val details = client.details(693134, Kind.MOVIE)

        assertEquals("yt-trailer", details.trailerYoutubeKey)
        assertEquals(12, details.cast.size)
        assertEquals(
            CastMember("Actor 1", "Role 1", "https://image.tmdb.org/t/p/w185/actor1.jpg"),
            details.cast[0],
        )
        assertNull(details.cast[1].photoUrl)
        assertEquals("Dune: Part Two", details.summary.title)
        assertEquals("2024", details.summary.year)
        assertEquals(listOf("Science Fiction", "Adventure"), details.summary.genres)
        assertEquals(167, details.runtimeMin)
        assertNull(details.seasonCount)
        assertEquals("https://image.tmdb.org/t/p/w500/logo-en.png", details.logoUrl)
        val url = server.takeRequest().requestUrl!!
        assertEquals("/3/movie/693134", url.encodedPath)
        assertEquals("credits,videos,images", url.queryParameter("append_to_response"))
        assertEquals("test-key", url.queryParameter("api_key"))
    }

    @Test
    fun details_ofSeries_fallsBackToTeaser_andReadsSeasonCount() = runTest {
        enqueue("details_tv.json")

        val details = client.details(100088, Kind.SERIES)

        assertEquals(Kind.SERIES, details.summary.kind)
        assertEquals("The Last of Us", details.summary.title)
        assertEquals(2, details.seasonCount)
        assertNull(details.runtimeMin)
        assertNull(details.logoUrl)
        assertNull(details.summary.backdropUrl)
        assertEquals("yt-teaser", details.trailerYoutubeKey)
        assertTrue(details.cast.isEmpty())
        assertEquals("/3/tv/100088", server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun season_mapsEpisodes() = runTest {
        enqueue("season.json")

        val episodes = client.season(100088, 1)

        assertEquals(
            listOf(
                EpisodeMeta(1, "When You're Lost in the Darkness", "Outbreak.", 81, "https://image.tmdb.org/t/p/w300/e1.jpg"),
                EpisodeMeta(2, "Infected", null, null, null),
            ),
            episodes,
        )
        assertEquals("/3/tv/100088/season/1?api_key=test-key", server.takeRequest().path)
    }

    @Test
    fun httpError_throwsIOException() {
        server.enqueue(MockResponse().setResponseCode(500))

        val error = assertThrows(IOException::class.java) {
            runTest { client.trendingToday() }
        }

        assertTrue(error.message!!.contains("500"))
        assertTrue("API key must not leak into errors", !error.message!!.contains("test-key"))
    }
}
