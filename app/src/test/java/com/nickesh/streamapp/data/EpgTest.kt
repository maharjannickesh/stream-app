package com.nickesh.streamapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpgTest {
    private fun entry(title: String, startTs: Long, stopTs: Long, nowPlaying: Boolean = false) =
        EpgEntry(title, null, startTs, stopTs, nowPlaying)

    private val rows = listOf(entry("A", 100, 200), entry("B", 200, 300), entry("C", 300, 400))

    @Test
    fun `decodes base64 titles`() {
        assertEquals("Newsday", Epg.decode("TmV3c2RheQ=="))
        assertEquals("Caf\u00e9\nLive", Epg.decode("Q2Fmw6kKTGl2ZQ=="))
    }

    @Test
    fun `passes plain text through`() {
        // "Newsday" and "News" are both accepted by a lenient base64 decoder.
        listOf("Newsday", "News", "The News at Ten", "Match!", "").forEach {
            assertEquals(it, Epg.decode(it))
        }
    }

    @Test
    fun `the flagged row wins over the clock and the following one is next`() {
        val flagged = listOf(rows[0].copy(nowPlaying = true), rows[1], rows[2])

        assertEquals(NowPlaying("A", "B", 100, 200), Epg.select(flagged, 350_000))
    }

    @Test
    fun `with no flag the row spanning now is picked`() {
        assertEquals(NowPlaying("B", "C", 200, 300), Epg.select(rows, 200_000))
        assertEquals(NowPlaying("C", null, 300, 400), Epg.select(rows, 399_999))
    }

    @Test
    fun `nothing is picked when no row is current`() {
        assertNull(Epg.select(emptyList(), 150_000))
        assertNull(Epg.select(rows, 400_000))
        assertNull(Epg.select(rows, 99_000))
    }

    @Test
    fun `progress is the elapsed share, kept between 0 and 1`() {
        val playing = NowPlaying("A", null, 100, 200)

        assertEquals(0.5f, playing.progress(150_000), 0.001f)
        assertEquals(0f, playing.progress(50_000), 0f)
        assertEquals(1f, playing.progress(900_000), 0f)
        assertEquals(0f, NowPlaying("A", null, 200, 200).progress(900_000), 0f)
    }
}
