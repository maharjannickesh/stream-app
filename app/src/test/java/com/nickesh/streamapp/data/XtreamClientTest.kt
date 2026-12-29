package com.nickesh.streamapp.data

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val HOUR = 3_600_000L

class XtreamClientTest {
    private val server = MockWebServer()
    private val cacheDir = Files.createTempDirectory("catalog").toFile()
    private lateinit var client: XtreamClient

    @Before
    fun setUp() {
        server.start()
        client = XtreamClient(OkHttpClient(), server.url("/").toString(), "u", "s3cret")
    }

    @After
    fun tearDown() {
        server.shutdown()
        cacheDir.deleteRecursively()
    }

    private fun fixture(name: String) = javaClass.getResource("/xtream/$name")!!.readText()

    private fun enqueueBody(body: String) = server.enqueue(MockResponse().setBody(body))

    private fun serveLists() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                when (request.requestUrl!!.queryParameter("action")) {
                    "get_vod_streams" -> MockResponse().setBody(fixture("vod_streams.json"))
                    "get_series" -> MockResponse().setBody(fixture("series.json"))
                    else -> MockResponse().setResponseCode(404)
                }
        }
    }

    @Test
    fun vodStreams_mapsTmdbIdAndContainer() = runTest {
        enqueueBody(fixture("vod_streams.json"))

        val entry = client.vodStreams().first()

        assertEquals(
            ProviderEntry(7, Kind.MOVIE, "EN - Dune (2021) 4K", 438631, "2021", "mkv", "4K", "EN"),
            entry,
        )
        assertEquals(
            "/player_api.php?username=u&password=s3cret&action=get_vod_streams",
            server.takeRequest().path,
        )
    }

    @Test
    fun blankOrMissingTmdb_isNull() = runTest {
        enqueueBody(fixture("vod_streams.json"))

        val (_, blank, missing) = client.vodStreams()

        assertNull(blank.tmdbId)
        assertEquals(8, blank.id)
        assertEquals("1995", blank.year)
        assertNull(missing.tmdbId)
        assertNull(missing.container)
        assertNull(missing.year)
        assertEquals("FR", missing.language)
    }

    @Test
    fun seriesList_mapsSeriesIdAndReleaseYear() = runTest {
        enqueueBody(fixture("series.json"))

        val (severance, dark) = client.seriesList()

        assertEquals(
            ProviderEntry(42, Kind.SERIES, "EN - Severance (2022)", 95396, "2022", null, null, "EN"),
            severance,
        )
        assertNull(dark.tmdbId)
        assertNull(dark.year)
        assertTrue(server.takeRequest().path!!.endsWith("&action=get_series"))
    }

    /**
     * 50,000 rows of ~8 KB each is ~400 MB, more than the 256 MB test heap (build.gradle.kts), so
     * buffering the body or decoding it into one tree runs out of memory. The body is generated as
     * it is read, so the fake server holds none of it.
     */
    @Test
    fun largeList_parsesAsStream() = runTest {
        val padding = "x".repeat(8_000)
        val source = object : Source {
            private val pending = Buffer().writeUtf8("[")
            private var next = 1

            override fun read(sink: Buffer, byteCount: Long): Long {
                while (pending.size < byteCount && next <= 50_000) {
                    pending.writeUtf8("""{"stream_id":$next,"name":"Movie $next","plot":"$padding"}""")
                    pending.writeUtf8(if (next == 50_000) "]" else ",")
                    next++
                }
                return pending.read(sink, byteCount)
            }

            override fun timeout() = Timeout.NONE
            override fun close() = Unit
        }
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(source.buffer().asResponseBody("application/json".toMediaType()))
                .build()
        }.build()

        val entries = XtreamClient(http, "http://h", "u", "p").vodStreams()

        assertEquals(50_000, entries.size)
        assertEquals(50_000, entries.last().id)
        assertEquals("Movie 50000", entries.last().rawName)
    }

    @Test
    fun seriesEpisodes_groupsBySeason_inEpisodeOrder() = runTest {
        enqueueBody(fixture("series_info.json"))

        val seasons = client.seriesEpisodes(42)

        assertEquals(setOf(1, 2), seasons.keys)
        assertEquals(
            listOf(
                ProviderEpisode(101, 1, 1, "Good News About Hell", "mp4"),
                ProviderEpisode(102, 1, 2, "Half Loop", "mkv"),
            ),
            seasons[1],
        )
        assertEquals(listOf(ProviderEpisode(201, 2, 1, "Episode 1", "mp4")), seasons[2])
        assertTrue(server.takeRequest().path!!.endsWith("&action=get_series_info&series_id=42"))
    }

    @Test
    fun seriesEpisodes_emptyOrArrayShapedEpisodes_returnsEmptyMap() = runTest {
        enqueueBody("""{"info":{},"episodes":[]}""")
        enqueueBody("""{"info":{}}""")

        assertEquals(emptyMap<Int, List<ProviderEpisode>>(), client.seriesEpisodes(1))
        assertEquals(emptyMap<Int, List<ProviderEpisode>>(), client.seriesEpisodes(1))
    }

    @Test
    fun failures_neverLeakThePassword() = runTest {
        server.enqueue(MockResponse().setResponseCode(403))
        // Some panels answer with the account object, password included, instead of a list.
        enqueueBody("""{"user_info":{"password":"s3cret"}}""")
        enqueueBody("""{"password":"s3cret",""")

        val errors = listOf(
            assertThrows(IOException::class.java) { kotlinx.coroutines.runBlocking { client.vodStreams() } },
            assertThrows(IOException::class.java) { kotlinx.coroutines.runBlocking { client.vodStreams() } },
            assertThrows(IOException::class.java) { kotlinx.coroutines.runBlocking { client.seriesEpisodes(1) } },
        )

        errors.forEach { assertFalse(it.stackTraceToString(), "s3cret" in it.stackTraceToString()) }
    }

    @Test
    fun movieUrl_format() {
        val client = XtreamClient(OkHttpClient(), "http://h:80", "u", "p")
        val entry = ProviderEntry(7, Kind.MOVIE, "Dune", null, null, "mkv", null, null)

        assertEquals("http://h:80/movie/u/p/7.mkv", client.movieUrl(entry))
    }

    @Test
    fun resumeUrl_matchesTheUrlItWasSavedFrom() {
        val client = XtreamClient(OkHttpClient(), "http://h:80", "u", "p")

        assertEquals("http://h:80/movie/u/p/7.mkv", client.resumeUrl(ResumeKind.MOVIE, 7, "mkv"))
        assertEquals("http://h:80/series/u/p/101.mp4", client.resumeUrl(ResumeKind.EPISODE, 101, "mp4"))
    }

    @Test
    fun episodeUrl_format_toleratesTrailingSlash_andEncodesCredentials() {
        val client = XtreamClient(OkHttpClient(), "http://h:80/", "u", "a/b c")

        assertEquals(
            "http://h:80/series/u/a%2Fb%20c/101.mp4",
            client.episodeUrl(ProviderEpisode(101, 1, 1, "Pilot", "mp4")),
        )
    }

    @Test
    fun request_rejectedSignIn_throwsAuthExceptionNamingOnlyTheStatus() {
        for (code in listOf(401, 403)) {
            server.enqueue(MockResponse().setResponseCode(code))

            val error = assertThrows(XtreamAuthException::class.java) {
                kotlinx.coroutines.runBlocking { client.vodStreams() }
            }

            assertEquals("Xtream get_vod_streams failed: HTTP $code", error.message)
        }
    }

    @Test
    fun catalog_servesCacheAtAnyAge_andOnlyRefreshRefetches() = runTest {
        serveLists()
        var time = 1_000_000L
        val catalog = ProviderCatalog(client, cacheDir) { time }

        val first = catalog.entries()
        assertEquals(listOf(7, 8, 9, 42, 43), first.map { it.id })
        assertEquals(2, server.requestCount)

        time += HOUR
        // A new instance, so the answer can only come from disk.
        assertEquals(first, ProviderCatalog(client, cacheDir) { time }.entries())
        assertEquals(2, server.requestCount)

        time += 24 * HOUR
        assertEquals(first, catalog.entries())
        assertEquals(2, server.requestCount)

        assertEquals(first, catalog.refresh())
        assertEquals(4, server.requestCount)
    }

    @Test
    fun catalog_refetchesWhenCacheIsCorrupt() = runTest {
        serveLists()
        val catalog = ProviderCatalog(client, cacheDir) { 0L }
        catalog.entries()
        File(cacheDir, "provider_catalog.json").writeText("{not json")

        assertEquals(5, catalog.entries().size)
        assertEquals(4, server.requestCount)
    }
}
