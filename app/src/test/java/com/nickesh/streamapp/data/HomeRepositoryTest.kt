package com.nickesh.streamapp.data

import java.io.IOException
import java.nio.file.Files
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private val TMDB_FAILED =
    HomeLoad.Failed("Can't reach the movie database. Check the connection and try again.")
private val PROVIDER_FAILED =
    HomeLoad.Failed("Can't reach your TV provider. Check the connection and try again.")

class HomeRepositoryTest {
    private val cacheDir = Files.createTempDirectory("home").toFile()

    @After
    fun tearDown() {
        cacheDir.deleteRecursively()
    }

    /** Answers every request from [body] without touching the network. */
    private fun http(body: (HttpUrl) -> String) = OkHttpClient.Builder().addInterceptor { chain ->
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body(chain.request().url).toResponseBody("application/json".toMediaType()))
            .build()
    }.build()

    private fun page(ids: List<Int>, mediaType: String? = null): String {
        val type = mediaType?.let { """"media_type":"$it",""" }.orEmpty()
        return ids.joinToString(",", """{"results":[""", "]}") { """{"id":$it,$type"title":"T$it"}""" }
    }

    private fun tmdb(trending: List<Int> = emptyList(), popular: List<Int> = emptyList()) =
        TmdbClient(
            http { url ->
                when (url.encodedPath) {
                    "/3/trending/all/day" -> page(trending, mediaType = "movie")
                    "/3/movie/popular" -> page(popular)
                    else -> page(emptyList())
                }
            },
            "key",
        )

    private fun catalog(http: OkHttpClient) =
        ProviderCatalog(XtreamClient(http, "http://provider", "u", "p"), cacheDir)

    /** A provider carrying the movies with these TMDB ids. */
    private fun provider(vararg tmdbIds: Int) = catalog(
        http { url ->
            if (url.queryParameter("action") != "get_vod_streams") "[]"
            else tmdbIds.joinToString(",", "[", "]") { """{"stream_id":$it,"name":"P$it","tmdb":$it}""" }
        },
    )

    private suspend fun ready(tmdb: TmdbClient, catalog: ProviderCatalog): HomeContent {
        val result = HomeRepository(tmdb, catalog).load()
        assertTrue(result.toString(), result is HomeLoad.Ready)
        return (result as HomeLoad.Ready).content
    }

    private fun List<PlayableTitle>.ids() = map { it.summary.tmdbId }

    @Test
    fun load_keepsOnlyPlayable_andCapsSlidesAt6() = runTest {
        val content = ready(tmdb(trending = (1..10).toList()), provider(1, 2, 4, 5, 6, 8, 9, 10))

        assertEquals(6, content.slides.size)
        assertEquals(listOf(1, 2, 4, 5, 6, 8), content.slides.ids())
        assertEquals(listOf(1), content.slides.first().sources.map { it.id })
    }

    @Test
    fun load_fewerThanSix_keepsWhatMatches() = runTest {
        val content = ready(tmdb(trending = (1..10).toList()), provider(3, 7))

        assertEquals(2, content.slides.size)
        assertEquals(listOf(3, 7), content.slides.ids())
    }

    @Test
    fun load_noMatches_isStillReady() = runTest {
        val content = ready(tmdb(trending = listOf(1, 2), popular = listOf(3)), provider())

        assertTrue(content.slides.isEmpty())
        assertTrue(content.popular.isEmpty())
    }

    @Test
    fun load_popularExcludesNothingInSlides_butHasNoDuplicatesWithinItself() = runTest {
        val content = ready(
            tmdb(trending = listOf(1, 2), popular = listOf(2, 3, 2, 9, 1, 3)),
            provider(1, 2, 3),
        )

        assertEquals(listOf(1, 2), content.slides.ids())
        assertEquals(listOf(2, 3, 1), content.popular.ids())
    }

    @Test
    fun load_capsPopularToTen() = runTest {
        val ids = (1..15).toList()
        val content = ready(
            tmdb(trending = ids, popular = ids),
            provider(*ids.toIntArray()),
        )

        assertEquals((1..10).toList(), content.popular.ids())
        assertTrue(content.slides.size <= 6)
    }

    @Test
    fun load_keepsMoreOfTrendingForTheScreensaver_cappedAt24() = runTest {
        val ids = (1..30).toList()
        val content = ready(tmdb(trending = ids), provider(*ids.filter { it != 2 }.toIntArray()))

        assertEquals(listOf(1, 3, 4, 5, 6, 7), content.slides.ids())
        assertEquals((1..25).filter { it != 2 }, content.screensaverTitles.ids())
    }

    private fun failingTmdb(error: Exception) = TmdbClient(http { throw error }, "key")

    private fun failingProvider(error: Exception) = catalog(http { throw error })

    @Test
    fun load_tmdbFailure_returnsFailedWithMessage() = runTest {
        assertEquals(TMDB_FAILED, HomeRepository(failingTmdb(IOException("down")), provider(1)).load())
    }

    @Test
    fun load_tmdbNonIoFailure_returnsFailedWithMessage() = runTest {
        assertEquals(TMDB_FAILED, HomeRepository(failingTmdb(RuntimeException("boom")), provider(1)).load())
    }

    @Test
    fun load_tmdbMalformedBody_returnsFailedWithMessage() = runTest {
        val garbled = TmdbClient(http { "<html>" }, "key")

        assertEquals(TMDB_FAILED, HomeRepository(garbled, provider(1)).load())
    }

    @Test
    fun load_providerFailure_returnsFailedWithMessage() = runTest {
        for (error in listOf(IOException("down"), RuntimeException("boom"))) {
            val repository = HomeRepository(tmdb(trending = listOf(1)), failingProvider(error))

            assertEquals(PROVIDER_FAILED, repository.load())
        }
    }

    @Test
    fun load_providerRejectsSignIn_saysSo() = runTest {
        val rejected = failingProvider(XtreamAuthException("Xtream get_vod_streams failed: HTTP 401"))

        assertEquals(
            HomeLoad.Failed(
                "Your TV provider sign-in was rejected. Check your provider username and password.",
            ),
            HomeRepository(tmdb(), rejected).load(),
        )
    }

    @Test
    fun load_failure_logsTheExceptionClassOnly() = runTest {
        val logger = Logger.getLogger(HomeRepository::class.java.name)
        val records = mutableListOf<LogRecord>()
        val handler = object : Handler() {
            override fun publish(record: LogRecord) {
                records += record
            }

            override fun flush() = Unit
            override fun close() = Unit
        }
        logger.addHandler(handler)
        try {
            HomeRepository(tmdb(), failingProvider(IOException("http://provider/?password=s3cret"))).load()
        } finally {
            logger.removeHandler(handler)
        }

        val record = records.single()
        assertEquals("Home load failed: IOException", record.message)
        assertNull(record.thrown)
    }

    @Test
    fun load_cancellation_isNotReportedAsFailure() {
        val cancelled = CancellationException("left the screen")
        listOf(
            HomeRepository(failingTmdb(cancelled), provider(1)),
            HomeRepository(tmdb(), failingProvider(cancelled)),
        ).forEach { repository ->
            assertThrows(CancellationException::class.java) { runBlocking { repository.load() } }
        }
    }
}
