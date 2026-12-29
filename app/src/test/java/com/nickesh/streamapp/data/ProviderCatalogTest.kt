package com.nickesh.streamapp.data

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ProviderCatalogTest {
    private val server = MockWebServer()
    private val cacheDir = Files.createTempDirectory("provider").toFile()
    private val file = File(cacheDir, "provider_catalog.json")
    private lateinit var client: XtreamClient

    /** The id of the one movie the server carries. */
    @Volatile private var movieId = 1
    @Volatile private var failing = false
    @Volatile private var onSeries: () -> Unit = {}

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (failing) return MockResponse().setResponseCode(500)
                return when (request.requestUrl!!.queryParameter("action")) {
                    "get_vod_streams" ->
                        MockResponse().setBody("""[{"stream_id":$movieId,"name":"Movie"}]""")
                    else -> {
                        onSeries()
                        MockResponse().setBody("[]")
                    }
                }
            }
        }
        server.start()
        client = XtreamClient(OkHttpClient(), server.url("/").toString(), "u", "p")
    }

    @After
    fun tearDown() {
        server.shutdown()
        cacheDir.deleteRecursively()
    }

    private fun catalog() = ProviderCatalog(client, cacheDir) { 1_000L }

    private fun List<ProviderEntry>.ids() = map { it.id }

    @Test
    fun `refresh fetches past a fresh cache and rewrites it`() = runTest {
        val catalog = catalog()
        catalog.entries()
        movieId = 2

        assertEquals(listOf(1), catalog.entries().ids())
        assertEquals(listOf(2), catalog.refresh().ids())
        assertEquals(4, server.requestCount)
        // A new instance, so the answer can only come from disk.
        assertEquals(listOf(2), catalog().entries().ids())
        assertEquals(4, server.requestCount)
    }

    @Test
    fun `a failed refresh throws and keeps the cache`() = runTest {
        val catalog = catalog()
        catalog.entries()
        failing = true

        assertTrue(runCatching { catalog.refresh() }.exceptionOrNull() is IOException)
        assertEquals(listOf(1), catalog.entries().ids())
    }

    @Test
    fun `clear removes the cache and its temp file`() = runTest {
        catalog().entries()
        File(cacheDir, "provider_catalog.json.tmp").writeText("half")

        ProviderCatalog.clear(cacheDir)

        assertTrue(cacheDir.listFiles()!!.isEmpty())
    }

    @Test
    fun `a refresh in flight during a clear does not write`() = runTest {
        val catalog = catalog()
        catalog.entries()
        onSeries = { ProviderCatalog.clear(cacheDir) }

        catalog.refresh()

        assertFalse(file.exists())
    }

    @Test
    fun `a catalog made before a clear never writes again but a new one does`() = runTest {
        val old = catalog()
        ProviderCatalog.clear(cacheDir)

        old.entries()
        old.refresh()
        assertFalse(file.exists())

        catalog().entries()
        assertTrue(file.exists())
    }
}
