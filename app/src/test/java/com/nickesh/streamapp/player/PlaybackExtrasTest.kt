package com.nickesh.streamapp.player

import android.view.KeyEvent
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.ProviderEntry
import com.nickesh.streamapp.data.ProviderEpisode
import com.nickesh.streamapp.data.ResumeItem
import com.nickesh.streamapp.data.ResumeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackExtrasTest {
    private val url = { e: ProviderEpisode -> "u-${e.id}" }

    private val current = ResumeItem(
        key = "series-7",
        kind = ResumeKind.EPISODE,
        tmdbId = 7,
        title = "Show",
        posterUrl = "poster",
        backdropUrl = "backdrop",
        subLabel = "S1 · E1",
        streamId = 101,
        container = "mp4",
        season = 1,
        episode = 1,
        positionMs = 5,
        durationMs = 10,
        updatedAt = 99,
        queued = true,
    )

    private fun copy(id: Int, quality: String) =
        ProviderEntry(id, Kind.SERIES, "Show", 7, null, null, quality, null)

    private fun episode(id: Int, season: Int, number: Int) =
        ProviderEpisode(id, season, number, "E$number", "mkv")

    @Test
    fun nextInTheSameCopy() {
        val copies = listOf(copy(1, "HD") to mapOf(1 to listOf(episode(101, 1, 1), episode(102, 1, 2))))

        val next = nextEpisodeFrom(current, copies, url)!!

        assertEquals("u-102", next.url)
        assertEquals("Show · S1 E2", next.label)
        assertEquals(
            current.copy(
                streamId = 102,
                container = "mkv",
                episode = 2,
                subLabel = "S1 · E2",
                positionMs = 0,
                durationMs = 0,
                updatedAt = 0,
                queued = false,
            ),
            next.resume,
        )
        assertEquals(listOf(PlayerSource("HD", "u-102")), next.sources)
    }

    @Test
    fun lastOfASeasonRollsIntoTheNextSeason() {
        val copies = listOf(
            copy(1, "HD") to mapOf(
                1 to listOf(episode(101, 1, 1)),
                2 to listOf(episode(201, 2, 1)),
            ),
        )

        val next = nextEpisodeFrom(current, copies, url)!!

        assertEquals(2, next.resume.season)
        assertEquals(1, next.resume.episode)
        assertEquals("Show · S2 E1", next.label)
        assertEquals("u-201", next.url)
    }

    @Test
    fun lastEpisodeOfTheSeriesHasNoNext() {
        val copies = listOf(copy(1, "HD") to mapOf(1 to listOf(episode(101, 1, 1))))

        assertNull(nextEpisodeFrom(current, copies, url))
    }

    @Test
    fun currentEpisodeInNoCopyHasNoNext() {
        val copies = listOf(copy(1, "HD") to mapOf(1 to listOf(episode(102, 1, 2))))

        assertNull(nextEpisodeFrom(current, copies, url))
    }

    @Test
    fun everyCopyWithTheNextEpisodeIsASource() {
        // The first copy lacks the current episode, so the second is the one followed.
        val copies = listOf(
            copy(1, "SD") to mapOf(1 to listOf(episode(202, 1, 2))),
            copy(2, "HD") to mapOf(1 to listOf(episode(101, 1, 1), episode(102, 1, 2))),
            copy(3, "4K") to mapOf(1 to listOf(episode(301, 1, 1))),
        )

        val next = nextEpisodeFrom(current, copies, url)!!

        assertEquals("u-102", next.url)
        assertEquals(102, next.resume.streamId)
        assertEquals(
            listOf(PlayerSource("SD", "u-202"), PlayerSource("HD", "u-102")),
            next.sources,
        )
    }

    @Test
    fun nextEpisodeNoCopyCarriesIsNotOffered() {
        // Listed under season 2 but numbered as season 3, so a lookup of season 3 finds nothing.
        val copies = listOf(
            copy(1, "HD") to mapOf(
                1 to listOf(episode(101, 1, 1)),
                2 to listOf(episode(301, 3, 1)),
            ),
        )

        assertNull(nextEpisodeFrom(current, copies, url))
    }

    @Test
    fun toStringHidesTheUrl() {
        val next = NextEpisode("http://example.invalid/secret", "A", current, emptyList())

        assertEquals("NextEpisode(label=A)", next.toString())
    }

    @Test
    fun nextButtonShowsInTheLastThirtySeconds() {
        assertTrue(shouldShowNextButton(false, 3_600_000, 3_570_000, true))
        assertTrue(shouldShowNextButton(false, 3_600_000, 3_585_000, true))
        assertTrue(shouldShowNextButton(false, 3_600_000, 3_599_999, true))
        assertTrue(shouldShowNextButton(false, 3_600_000, 3_600_000, true))
    }

    @Test
    fun nextButtonStaysAwayUntilThen() {
        assertFalse(shouldShowNextButton(false, 3_600_000, 3_569_999, true))
        assertFalse(shouldShowNextButton(false, 3_600_000, 3_500_000, true))
    }

    @Test
    fun noNextButtonWithoutAnEndOrANextEpisode() {
        assertFalse(shouldShowNextButton(true, 3_600_000, 3_590_000, true))
        assertFalse(shouldShowNextButton(false, 0, 0, true))
        // Media3's "unknown" length.
        assertFalse(shouldShowNextButton(false, Long.MIN_VALUE + 1, 0, true))
        assertFalse(shouldShowNextButton(false, 3_600_000, 3_590_000, false))
    }

    @Test
    fun okTogglesPlayOnlyWhileTheControlsAreHidden() {
        assertTrue(togglesPlayOnOk(KeyEvent.KEYCODE_DPAD_CENTER, controlsShown = false))
        assertTrue(togglesPlayOnOk(KeyEvent.KEYCODE_ENTER, controlsShown = false))
        assertTrue(togglesPlayOnOk(KeyEvent.KEYCODE_NUMPAD_ENTER, controlsShown = false))
        assertFalse(togglesPlayOnOk(KeyEvent.KEYCODE_DPAD_CENTER, controlsShown = true))
        assertFalse(togglesPlayOnOk(KeyEvent.KEYCODE_DPAD_DOWN, controlsShown = false))
    }
}
