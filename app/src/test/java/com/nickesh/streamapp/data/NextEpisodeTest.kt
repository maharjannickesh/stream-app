package com.nickesh.streamapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextEpisodeTest {
    private fun episode(season: Int, number: Int) =
        ProviderEpisode(season * 100 + number, season, number, "S${season}E$number", "mkv")

    private fun season(season: Int, vararg numbers: Int) =
        season to numbers.map { episode(season, it) }

    private val show = mapOf(season(1, 1, 2, 8), season(2, 1, 2))

    @Test
    fun nextNumberWithinASeason() {
        assertEquals(episode(1, 2), nextEpisode(show, 1, 1))
    }

    @Test
    fun lastOfASeasonRollsIntoTheNextSeason() {
        assertEquals(episode(2, 1), nextEpisode(show, 1, 8))
    }

    @Test
    fun lastOfTheSeriesHasNoNext() {
        assertNull(nextEpisode(show, 2, 2))
    }

    @Test
    fun specialsComeBeforeTheFirstSeason() {
        val withSpecials = mapOf(season(1, 1), season(0, 1, 2))

        assertEquals(episode(1, 1), nextEpisode(withSpecials, 0, 2))
    }

    @Test
    fun seasonsAreTakenInNumericOrder() {
        val unordered = mapOf(season(10, 1), season(3, 1), season(2, 1))

        assertEquals(episode(3, 1), nextEpisode(unordered, 2, 1))
        assertEquals(episode(10, 1), nextEpisode(unordered, 3, 1))
    }

    @Test
    fun aSeasonWithNoEpisodesIsPassedOver() {
        val gap = mapOf(season(1, 1), season(2), season(3, 2, 1))

        assertEquals(episode(3, 1), nextEpisode(gap, 1, 1))
    }

    @Test
    fun unknownEpisodeHasNoNext() {
        assertNull(nextEpisode(show, 3, 1))
        assertNull(nextEpisode(show, 1, 3))
        assertNull(nextEpisode(emptyMap(), 1, 1))
    }

    @Test
    fun episodesOutOfOrderAreTakenByNumber() {
        val unordered = mapOf(season(1, 3, 1, 2))

        assertEquals(episode(1, 2), nextEpisode(unordered, 1, 1))
        assertEquals(episode(1, 3), nextEpisode(unordered, 1, 2))
    }
}
