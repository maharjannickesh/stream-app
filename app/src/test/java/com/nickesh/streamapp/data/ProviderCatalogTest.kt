package com.nickesh.streamapp.data

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    @Volatile private var noMovies = false
    @Volatile private var onSeries: () -> Unit = {}

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (failing) return MockResponse().setResponseCode(500)
                return when (request.requestUrl!!.queryParameter("action")) {
                    "get_vod_streams" ->
                        MockResponse().setBody(
                            if (noMovies) "[]" else """[{"stream_id":$movieId,"name":"Movie"}]""",
                        )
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

    private var clock = 1_000L

    private fun catalog() = ProviderCatalog(client, cacheDir) { clock }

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

    @Test
    fun entries_returnsStaleCache_withoutFetching() = runTest {
        catalog().entries()
        val requests = server.requestCount
        clock += 25 * 60 * 60 * 1000L
        failing = true

        assertEquals(listOf(1), catalog().entries().ids())
        assertEquals(requests, server.requestCount)
    }

    @Test
    fun entries_fetchesWhenNoCache() = runTest {
        assertFalse(file.exists())

        assertEquals(listOf(1), catalog().entries().ids())
        assertEquals(2, server.requestCount)
        assertTrue(file.exists())
    }

    @Test
    fun ageMs_isNullWithoutCache_andReflectsFetchedAt() = runTest {
        val catalog = catalog()
        assertNull(catalog.ageMs())
        assertEquals(0, server.requestCount)

        catalog.entries()
        clock += 5_000L

        assertEquals(5_000L, catalog.ageMs())
    }

    @Test
    fun ageMs_readsTheSidecar_notTheCatalog() = runTest {
        catalog().entries()
        file.writeText("{not json")
        clock += 5_000L

        assertEquals(5_000L, catalog().ageMs())
    }

    @Test
    fun ageMs_fallsBackToTheFileTime_forACacheWithoutASidecar() = runTest {
        val sidecar = File(cacheDir, "provider_catalog.json.fetchedAt")
        catalog().entries()
        assertTrue(sidecar.delete())
        assertTrue(file.setLastModified(10_000L))
        clock = 15_000L

        assertEquals(5_000L, catalog().ageMs())

        assertTrue(file.delete())
        assertNull(catalog().ageMs())
    }

    @Test
    fun entries_returnsCache_whileRefreshIsMidFetch() = runTest {
        val catalog = catalog()
        catalog.entries()
        movieId = 2
        val fetching = CountDownLatch(1)
        val release = CountDownLatch(1)
        onSeries = {
            fetching.countDown()
            release.await(10, TimeUnit.SECONDS)
        }
        val refresh = async(Dispatchers.IO) { catalog.refresh() }
        assertTrue(fetching.await(5, TimeUnit.SECONDS))

        // A real dispatcher, so the timeout is real time and not the test's virtual clock.
        val cached = withContext(Dispatchers.Default) {
            withTimeoutOrNull(2_000L) { catalog.entries() }
        }
        release.countDown()

        assertEquals(listOf(1), cached?.ids())
        assertEquals(listOf(2), refresh.await().ids())
    }

    @Test
    fun emptyCatalog_isReturnedButNeverCached() = runTest {
        noMovies = true
        val catalog = catalog()

        assertTrue(catalog.entries().isEmpty())
        assertFalse(file.exists())
        assertNull(catalog.ageMs())

        noMovies = false
        assertEquals(listOf(1), catalog.entries().ids())
        noMovies = true
        clock += 5_000L
        assertTrue(catalog.refresh().isEmpty())
        assertEquals(listOf(1), catalog.entries().ids())
        assertEquals(5_000L, catalog.ageMs())
    }

    @Test
    fun refresh_alwaysFetches_evenWithFreshCache() = runTest {
        val catalog = catalog()
        catalog.entries()
        movieId = 2

        assertEquals(listOf(2), catalog.refresh().ids())
        assertEquals(4, server.requestCount)
    }
}
