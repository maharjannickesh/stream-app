package com.nickesh.streamapp.data

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    private fun enqueuePage(page: Int, totalPages: Int) = server.enqueue(
        MockResponse().setBody(
            """
            {"page":$page,"total_pages":$totalPages,"results":[
              {"id":1,"title":"The Conjuring","release_date":"2013-07-18",
               "vote_average":7.5,"genre_ids":[27],"poster_path":"/p1.jpg"},
              {"id":2,"title":"Second","name":"Second"}
            ]}
            """,
        ),
    )

    @Test
    fun discover_queriesByGenreAndPopularity_andReportsPaging() = runTest {
        enqueuePage(page = 2, totalPages = 5)

        val result = client.discover(Kind.MOVIE, 27, 2)

        assertEquals(listOf("The Conjuring", "Second"), result.titles.map { it.title })
        assertEquals(listOf(Kind.MOVIE, Kind.MOVIE), result.titles.map { it.kind })
        assertEquals(listOf("Horror"), result.titles[0].genres)
        assertEquals("https://image.tmdb.org/t/p/w342/p1.jpg", result.titles[0].posterUrl)
        assertEquals(2, result.page)
        assertEquals(5, result.totalPages)
        assertTrue(result.hasMore)
        val url = server.takeRequest().requestUrl!!
        assertEquals("/3/discover/movie", url.encodedPath)
        assertEquals("27", url.queryParameter("with_genres"))
        assertEquals("popularity.desc", url.queryParameter("sort_by"))
        assertEquals("2", url.queryParameter("page"))
        assertEquals("false", url.queryParameter("include_adult"))
    }

    @Test
    fun discover_ofSeries_onTheLastPage_hasNoMore() = runTest {
        enqueuePage(page = 3, totalPages = 3)

        val result = client.discover(Kind.SERIES, 18, 3)

        assertFalse(result.hasMore)
        assertEquals(Kind.SERIES, result.titles[0].kind)
        assertEquals("/3/discover/tv", server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun hasMore_stopsAtTmdbsPageLimit() {
        assertFalse(TitlePage(emptyList(), page = 500, totalPages = 999).hasMore)
        assertTrue(TitlePage(emptyList(), page = 499, totalPages = 999).hasMore)
    }

    @Test
    fun search_ofSeries_encodesTheQuery_andMapsToSeries() = runTest {
        enqueuePage(page = 1, totalPages = 1)

        val result = client.search(Kind.SERIES, "the con")

        assertEquals(listOf(Kind.SERIES, Kind.SERIES), result.titles.map { it.kind })
        val url = server.takeRequest().requestUrl!!
        assertEquals("/3/search/tv", url.encodedPath)
        assertEquals("the con", url.queryParameter("query"))
        assertTrue(url.encodedQuery!!.contains("query=the%20con"))
        assertEquals("1", url.queryParameter("page"))
        assertEquals("false", url.queryParameter("include_adult"))
    }

    @Test
    fun search_ofMovies_usesTheMovieEndpoint() = runTest {
        enqueuePage(page = 2, totalPages = 4)

        val result = client.search(Kind.MOVIE, "dune", 2)

        assertEquals(Kind.MOVIE, result.titles[0].kind)
        val url = server.takeRequest().requestUrl!!
        assertEquals("/3/search/movie", url.encodedPath)
        assertEquals("2", url.queryParameter("page"))
    }

    @Test
    fun trending_ofOneKind_usesThatEndpoint() = runTest {
        enqueuePage(page = 1, totalPages = 1)
        enqueuePage(page = 1, totalPages = 1)

        val movies = client.trending(Kind.MOVIE)
        val shows = client.trending(Kind.SERIES)

        assertEquals(listOf(Kind.MOVIE, Kind.MOVIE), movies.map { it.kind })
        assertEquals(listOf(Kind.SERIES, Kind.SERIES), shows.map { it.kind })
        assertEquals("/3/trending/movie/day", server.takeRequest().requestUrl!!.encodedPath)
        assertEquals("/3/trending/tv/day", server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun discover_httpError_namesThePathButNotTheKey() {
        server.enqueue(MockResponse().setResponseCode(500))

        val error = assertThrows(IOException::class.java) {
            runTest { client.discover(Kind.MOVIE, 27) }
        }

        assertTrue(error.message!!.contains("discover/movie"))
        assertFalse("API key must not leak into errors", error.message!!.contains("test-key"))
    }
}
