package com.nickesh.streamapp.data

import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

private val CATEGORIES = """[
    {"category_id":"686","category_name":"ASIA| NEPAL","parent_id":0},
    {"category_id":"12","category_name":"UK| SKY CINEMA ᴴᴰ/ᴿᴬᵂ","parent_id":0},
    {"category_name":"no id"}
]"""

private val STREAMS = """[
    {"stream_id":501,"name":"UK: SKY NEWS HD","stream_icon":"http://logo.example/sky.png",
     "epg_channel_id":"skynews.uk","tv_archive":1,"tv_archive_duration":3,"category_id":"12"},
    {"stream_id":"502","name":"NP: HIMALAYA TV","stream_icon":"","epg_channel_id":"",
     "tv_archive":0,"category_id":"686"},
    {"stream_id":503,"name":"##### NEPAL #####","stream_icon":null,"epg_channel_id":null,
     "category_id":"686"},
    {"name":"no id"}
]"""

private val EPG = """{"epg_listings":[
    {"id":"1","title":"TmV3c2RheQ==","description":"V29ybGQgbmV3cy4=",
     "start":"2026-12-28 08:00:00","end":"2026-12-28 09:00:00",
     "start_timestamp":"1798444800","stop_timestamp":"1798448400","now_playing":1},
    {"id":"2","title":"U3BvcnRzZGF5","description":"",
     "start_timestamp":"1798448400","stop_timestamp":"1798450200","now_playing":0},
    {"id":"3","start_timestamp":"1798450200","stop_timestamp":"1798452000"}
]}"""

class XtreamClientLiveTest {
    private val server = MockWebServer().apply { start() }
    private val client = XtreamClient(OkHttpClient(), server.url("/").toString(), "u", "s3cret")

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun liveCategories_mapsIdAndRawName() = runTest {
        server.enqueue(MockResponse().setBody(CATEGORIES))

        assertEquals(
            listOf(
                LiveCategory("686", "ASIA| NEPAL"),
                LiveCategory("12", "UK| SKY CINEMA ᴴᴰ/ᴿᴬᵂ"),
            ),
            client.liveCategories(),
        )
        assertEquals(
            "/player_api.php?username=u&password=s3cret&action=get_live_categories",
            server.takeRequest().path,
        )
    }

    @Test
    fun liveStreams_mapsChannels_keepingSeparators_withRegionUnfilled() = runTest {
        server.enqueue(MockResponse().setBody(STREAMS))

        assertEquals(
            listOf(
                Channel(501, "UK: SKY NEWS HD", "http://logo.example/sky.png", "skynews.uk", "12", "", true),
                Channel(502, "NP: HIMALAYA TV", null, null, "686", "", false),
                Channel(503, "##### NEPAL #####", null, null, "686", "", false),
            ),
            client.liveStreams(),
        )
        assertEquals(
            "/player_api.php?username=u&password=s3cret&action=get_live_streams",
            server.takeRequest().path,
        )
    }

    @Test
    fun liveStreams_canAskForOneCategory() = runTest {
        server.enqueue(MockResponse().setBody("[]"))

        assertEquals(emptyList<Channel>(), client.liveStreams("686"))
        assertEquals(
            "/player_api.php?username=u&password=s3cret&action=get_live_streams&category_id=686",
            server.takeRequest().path,
        )
    }

    @Test
    fun failures_neverLeakThePassword() {
        server.enqueue(MockResponse().setBody("""{"user_info":{"password":"s3cret"}}"""))
        server.enqueue(MockResponse().setBody("""[{"password":"s3cret","""))

        val errors = listOf(
            assertThrows(IOException::class.java) { runBlocking { client.liveCategories() } },
            assertThrows(IOException::class.java) { runBlocking { client.liveStreams() } },
        )

        errors.forEach { assertFalse("s3cret" in it.stackTraceToString()) }
    }

    @Test
    fun shortEpg_decodesTitlesFlagsAndTimestamps() = runTest {
        server.enqueue(MockResponse().setBody(EPG))

        assertEquals(
            listOf(
                EpgEntry("Newsday", "World news.", 1798444800, 1798448400, true),
                EpgEntry("Sportsday", null, 1798448400, 1798450200, false),
            ),
            client.shortEpg(501),
        )
        assertEquals(
            "/player_api.php?username=u&password=s3cret&action=get_short_epg&stream_id=501&limit=4",
            server.takeRequest().path,
        )
    }

    @Test
    fun shortEpg_withNoListingsIsEmpty() = runTest {
        server.enqueue(MockResponse().setBody("""{"epg_listings":[]}"""))
        server.enqueue(MockResponse().setBody("{}"))

        assertEquals(emptyList<EpgEntry>(), client.shortEpg(501, 2))
        assertEquals(emptyList<EpgEntry>(), client.shortEpg(501, 2))
    }

    @Test
    fun liveUrl_format() {
        val client = XtreamClient(OkHttpClient(), "http://h:80/", "u", "a/b c")

        assertEquals("http://h:80/live/u/a%2Fb%20c/501.ts", client.liveUrl(501))
        assertEquals("http://h:80/live/u/a%2Fb%20c/501.m3u8", client.liveUrl(501, "m3u8"))
    }
}
