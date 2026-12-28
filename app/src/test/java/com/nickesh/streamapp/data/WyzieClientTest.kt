package com.nickesh.streamapp.data

import com.nickesh.streamapp.player.forPicker
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

private const val SAMPLE = """[
  {"id":"1","url":"https://sub.wyzie.io/c/movie/1.vtt","display":"English","language":"en",
   "format":"vtt","isHearingImpaired":false,"source":"x","extra":{"a":1}},
  {"id":"2","url":"https://sub.wyzie.io/c/episode/2.vtt","display":"Spanish","language":"es",
   "format":"srt","isHearingImpaired":true}
]"""

class WyzieClientTest {
    private val server = MockWebServer()
    private lateinit var client: WyzieClient

    @Before
    fun start() {
        server.start()
        client = WyzieClient(OkHttpClient(), server.url("/").toString())
    }

    @After
    fun stop() = server.shutdown()

    @Test
    fun `maps the results of a movie search`() = runBlocking {
        server.enqueue(MockResponse().setBody(SAMPLE))

        val results = client.search(550, key = "k", language = "en")

        assertEquals(
            listOf(
                Subtitle("https://sub.wyzie.io/c/movie/1.vtt", "English", "en", "vtt"),
                Subtitle("https://sub.wyzie.io/c/episode/2.vtt", "Spanish", "es", "srt"),
            ),
            results,
        )
        val url = server.takeRequest().requestUrl!!
        assertEquals("/search", url.encodedPath)
        assertEquals("550", url.queryParameter("id"))
        assertEquals("k", url.queryParameter("key"))
        assertEquals("en", url.queryParameter("language"))
        assertEquals("srt,vtt", url.queryParameter("format"))
        assertEquals("vtt", url.queryParameter("to"))
        assertNull(url.queryParameter("season"))
        assertNull(url.queryParameter("episode"))
    }

    @Test
    fun `an episode search sends the season and episode together`() = runBlocking {
        server.enqueue(MockResponse().setBody(SAMPLE))
        server.enqueue(MockResponse().setBody("[]"))

        client.search(1399, season = 2, episode = 3, key = "k")
        client.search(1399, season = 2, key = "k", language = " ")

        val both = server.takeRequest().requestUrl!!
        assertEquals("2", both.queryParameter("season"))
        assertEquals("3", both.queryParameter("episode"))
        val one = server.takeRequest().requestUrl!!
        assertNull(one.queryParameter("season"))
        assertNull(one.queryParameter("language"))
    }

    @Test
    fun `the picker lists the preferred language first, then the rest by name, once each`() {
        fun sub(display: String, language: String, url: String = display) =
            Subtitle(url, display, language, "vtt")
        val found = listOf(
            sub("Spanish", "es"),
            sub("English", "en", "first"),
            sub("arabic", "ar"),
            sub("English", "en", "second"),
            sub("French", "fr"),
        )

        val listed = forPicker(found, "EN")

        assertEquals(listOf("English", "arabic", "French", "Spanish"), listed.map { it.display })
        assertEquals("first", listed.first().url)
        assertEquals(
            listOf("arabic", "English", "French", "Spanish"),
            forPicker(found, "").map { it.display },
        )
    }

    @Test
    fun `an empty, garbage or failed response is an empty list`() = runBlocking {
        val responses = listOf(
            MockResponse().setBody("[]"),
            MockResponse().setBody(""),
            MockResponse().setBody("<html>oops</html>"),
            MockResponse().setBody("""{"message":"no subtitles"}"""),
            MockResponse().setBody("""[1, "x", {}, {"url":"file:///etc/hosts","display":"E"}]"""),
            MockResponse().setResponseCode(401).setBody(SAMPLE),
        )
        responses.forEach {
            server.enqueue(it)
            assertEquals(emptyList<Subtitle>(), client.search(550, key = "k"))
        }
    }
}
