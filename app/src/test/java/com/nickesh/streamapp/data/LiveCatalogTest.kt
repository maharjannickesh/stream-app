package com.nickesh.streamapp.data

import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val DAY_MS = 24 * 60 * 60 * 1000L
private const val PASSWORD = "s3cret-pass"

class LiveCatalogTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer().apply { start() }
    private val client = XtreamClient(OkHttpClient(), server.url("/").toString(), "u", PASSWORD)
    private var now = 1_000_000L

    private val categories = """[{"category_id":"12","category_name":"UK| SKY"}]"""

    @After
    fun tearDown() = server.shutdown()

    private fun catalog() = LiveCatalog(client, folder.root) { now }

    private fun enqueue(body: String) = server.enqueue(MockResponse().setBody(body))

    private fun stream(id: Int, logo: String = "http://logo.example/$id.png") =
        """{"stream_id":$id,"name":"UK: CH $id","stream_icon":"$logo","category_id":"12"}"""

    private fun channel(id: Int, logo: String? = "http://logo.example/$id.png") =
        Channel(id, "UK: CH $id", logo, null, "12", "", false)

    private fun file(name: String) = File(folder.root, name)

    @Test
    fun `categories round trip through the cache`() = runTest {
        enqueue(categories)

        val first = catalog().categories()
        val second = catalog().categories()

        assertEquals(listOf(LiveCategory("12", "UK| SKY")), first)
        assertEquals(first, second)
        assertEquals(1, server.requestCount)
        assertTrue(file("live_categories.json").exists())
        assertFalse(file("live_categories.json.tmp").exists())
    }

    @Test
    fun `channels are cached per category`() = runTest {
        enqueue("[${stream(1)}]")
        enqueue("[]")

        assertEquals(listOf(channel(1)), catalog().channels("12"))
        assertEquals(emptyList<Channel>(), catalog().channels("13"))
        assertEquals(listOf(channel(1)), catalog().channels("12"))

        assertEquals(2, server.requestCount)
        assertTrue(file("live_ch_12.json").exists())
        assertFalse(file("live_ch_12.json.tmp").exists())
    }

    @Test
    fun `a cache older than a day is fetched again`() = runTest {
        enqueue("[${stream(1)}]")
        enqueue("[${stream(2)}]")
        catalog().channels("12")

        now += DAY_MS
        assertEquals(listOf(channel(1)), catalog().channels("12"))
        now += 1
        assertEquals(listOf(channel(2)), catalog().channels("12"))
    }

    @Test
    fun `a corrupt cache is fetched again rather than thrown`() = runTest {
        file("live_categories.json").writeText("{not json")
        file("live_ch_12.json").writeText("""{"fetchedAt":1}""")
        enqueue(categories)
        enqueue("[${stream(1)}]")

        assertEquals(1, catalog().categories().size)
        assertEquals(listOf(channel(1)), catalog().channels("12"))
    }

    @Test
    fun `a category id cannot name a file outside the cache`() = runTest {
        enqueue("[${stream(1)}]")

        catalog().channels("../../x")

        assertTrue(file("live_ch_______x.json").exists())
    }

    @Test
    fun `nothing secret is written to disk`() = runTest {
        val host = server.hostName
        val rows = listOf(
            stream(1, "http://$host:${server.port}/logo.png"),
            stream(2, "HTTPS://${host.uppercase()}/picons/2.png"),
            stream(3, "http://other.example/live/u/$PASSWORD/3.ts"),
            stream(4, "http://other.example/get.php?password=$PASSWORD"),
            stream(5),
        )
        enqueue(categories)
        enqueue(rows.joinToString(",", "[", "]"))

        catalog().categories()
        val channels = catalog().channels("12")

        assertEquals(listOf(null, null, null, null, channel(5).logoUrl), channels.map { it.logoUrl })
        folder.root.listFiles()!!.forEach {
            val text = it.readText()
            assertFalse(it.name, text.contains(host, ignoreCase = true))
            assertFalse(it.name, PASSWORD in text)
            assertFalse(it.name, "/live/" in text)
        }
        assertNull(channels.first().logoUrl)
    }

    @Test
    fun `clear removes the live files and nothing else`() = runTest {
        enqueue(categories)
        enqueue("[]")
        catalog().categories()
        catalog().channels("12")
        file("resume.json").writeText("[]")

        LiveCatalog.clear(folder.root)

        assertEquals(listOf("resume.json"), folder.root.list()!!.toList())
    }

    @Test
    fun `clear removes half-written files too`() {
        file("live_categories.json.tmp").writeText("x")
        file("live_ch_12.json.tmp").writeText("x")

        LiveCatalog.clear(folder.root)

        assertEquals(emptyList<String>(), folder.root.list()!!.toList())
    }

    @Test
    fun `a catalog made before a clear writes nothing after it`() = runTest {
        enqueue(categories)
        enqueue("[]")
        val old = catalog()

        LiveCatalog.clear(folder.root)
        old.categories()
        old.channels("12")

        assertEquals(emptyList<String>(), folder.root.list()!!.toList())
    }

    @Test
    fun `a refresh fetches past a fresh cache and rewrites it`() = runTest {
        enqueue(categories)
        enqueue("[${stream(1)}]")
        enqueue("""[{"category_id":"13","category_name":"UK| PPV"}]""")
        enqueue("[${stream(2)}]")
        catalog().categories()
        catalog().channels("12")

        val fresh = catalog()
        assertEquals(listOf(LiveCategory("13", "UK| PPV")), fresh.refreshCategories())
        assertEquals(listOf(channel(2)), fresh.refreshChannels("12"))
        assertEquals(4, server.requestCount)
        // What the next reader gets is what was just fetched.
        assertEquals(listOf(LiveCategory("13", "UK| PPV")), catalog().categories())
        assertEquals(listOf(channel(2)), catalog().channels("12"))
        assertEquals(4, server.requestCount)
    }

    @Test
    fun `a refresh that fails leaves the cache as it was`() = runTest {
        enqueue("[${stream(1)}]")
        server.enqueue(MockResponse().setResponseCode(500))
        catalog().channels("12")

        assertThrows(IOException::class.java) { runBlocking { catalog().refreshChannels("12") } }
        assertEquals(listOf(channel(1)), catalog().channels("12"))
    }

    @Test
    fun `an empty refresh does not overwrite a good cache`() = runTest {
        enqueue(categories)
        enqueue("[${stream(1)}]")
        enqueue("[]")
        enqueue("[]")
        catalog().categories()
        catalog().channels("12")

        assertEquals(1, catalog().refreshCategories().size)
        assertEquals(listOf(channel(1)), catalog().refreshChannels("12"))
        assertEquals(1, catalog().categories().size)
        assertEquals(listOf(channel(1)), catalog().channels("12"))
    }

    @Test
    fun `a refresh writes nothing secret`() = runTest {
        enqueue("[${stream(1, "http://${server.hostName}:${server.port}/$PASSWORD.png")}]")

        assertEquals(listOf(channel(1, logo = null)), catalog().refreshChannels("12"))
        val text = file("live_ch_12.json").readText()
        assertFalse(text.contains(server.hostName, ignoreCase = true))
        assertFalse(PASSWORD in text)
    }

    @Test
    fun `a refresh by a catalog made before a clear writes nothing`() = runTest {
        enqueue(categories)
        enqueue("[${stream(1)}]")
        val old = catalog()

        LiveCatalog.clear(folder.root)
        old.refreshCategories()
        old.refreshChannels("12")

        assertEquals(emptyList<String>(), folder.root.list()!!.toList())
    }

    @Test
    fun `there is a cache only once the categories are written and until they expire`() = runTest {
        assertFalse(catalog().hasCache())
        enqueue(categories)
        catalog().categories()
        assertTrue(catalog().hasCache())
        now += DAY_MS + 1
        assertFalse(catalog().hasCache())
    }

    @Test
    fun `invalidated channels are fetched again while the categories are not`() = runTest {
        enqueue(categories)
        enqueue("[${stream(1)}]")
        enqueue("[${stream(2)}]")
        catalog().categories()
        catalog().channels("12")
        val before = LiveCatalog.invalidations

        now += 1
        catalog().invalidateChannels()

        assertEquals(before + 1, LiveCatalog.invalidations)
        catalog().categories()
        assertEquals(listOf(channel(2)), catalog().channels("12"))
        // Once fetched again it is fresh again.
        assertEquals(listOf(channel(2)), catalog().channels("12"))
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `invalidated channels are still given if fetching them fails`() = runTest {
        enqueue("[${stream(1)}]")
        server.enqueue(MockResponse().setResponseCode(500))
        enqueue("[${stream(2)}]")
        catalog().channels("12")
        now += 1
        catalog().invalidateChannels()
        val reader = catalog()

        assertEquals(listOf(channel(1)), reader.channels("12"))
        assertEquals(1, reader.fallbacks)
        // The next read tries the provider again.
        assertEquals(listOf(channel(2)), reader.channels("12"))
    }

    @Test
    fun `expired channels are not given if fetching them fails`() = runTest {
        enqueue("[${stream(1)}]")
        server.enqueue(MockResponse().setResponseCode(500))
        catalog().channels("12")
        now += 1
        catalog().invalidateChannels()
        now += DAY_MS

        assertThrows(IOException::class.java) { runBlocking { catalog().channels("12") } }
    }

    @Test
    fun `clear removes the invalidation mark, and an old catalog cannot set one`() = runTest {
        val old = catalog()
        old.invalidateChannels()

        LiveCatalog.clear(folder.root)
        old.invalidateChannels()

        assertEquals(emptyList<String>(), folder.root.list()!!.toList())
    }

    @Test
    fun `what is written at or after the mark is fresh`() = runTest {
        enqueue("[${stream(1)}]")
        val since = now
        catalog().channels("12")
        now += 5
        catalog().invalidateChannels(since)

        assertEquals(listOf(channel(1)), catalog().channels("12"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `an empty answer after invalidation keeps the cached channels`() = runTest {
        enqueue("[${stream(1)}]")
        enqueue("[]")
        enqueue("[]")
        catalog().channels("12")
        now += 1
        catalog().invalidateChannels()

        assertEquals(listOf(channel(1)), catalog().channels("12"))
        assertEquals(listOf(channel(1)), catalog().channels("12"))
    }

    @Test
    fun `an empty list that is still empty is written again`() = runTest {
        enqueue("[]")
        enqueue("[]")
        enqueue("[]")
        catalog().channels("12")
        now += 1
        catalog().refreshChannels("12")
        catalog().invalidateChannels()

        assertEquals(emptyList<Channel>(), catalog().channels("12"))
        assertEquals(2, server.requestCount)
    }
}
