package com.nickesh.streamapp.player

import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.ProviderEntry
import com.nickesh.streamapp.data.ProviderEpisode
import org.junit.Assert.assertEquals
import org.junit.Test

class SourceResolutionTest {
    private fun entry(id: Int, quality: String?, language: String? = null) =
        ProviderEntry(id, Kind.SERIES, "X", 2, null, null, quality, language)

    private fun episode(id: Int, season: Int, number: Int) =
        ProviderEpisode(id, season, number, "E", "mkv")

    @Test
    fun movieSourcesFromLabelsAndAddressesEachCopy() {
        assertEquals(
            listOf(PlayerSource("4K", "u/1"), PlayerSource("1080p FR", "u/2")),
            movieSourcesFrom(listOf(entry(1, "4K"), entry(2, "1080p", "FR"))) { "u/${it.id}" },
        )
    }

    @Test
    fun movieSourcesFromNoCopiesIsEmpty() {
        assertEquals(emptyList<PlayerSource>(), movieSourcesFrom(emptyList()) { "u" })
    }

    @Test
    fun episodeSourcesFromSkipsCopiesWithoutTheEpisode() {
        val copies = listOf(
            entry(1, "4K") to mapOf(2 to listOf(episode(10, 2, 2), episode(11, 2, 3))),
            // Has the season, not the episode; and the number in another season.
            entry(2, "720p") to mapOf(1 to listOf(episode(20, 1, 3)), 2 to listOf(episode(21, 2, 1))),
            entry(3, null, "FR") to mapOf(2 to listOf(episode(30, 2, 3))),
        )
        assertEquals(
            listOf(PlayerSource("4K", "e/11"), PlayerSource("FR", "e/30")),
            episodeSourcesFrom(copies, season = 2, episode = 3) { "e/${it.id}" },
        )
    }

    @Test
    fun episodeSourcesFromAnEpisodeNoCopyHasIsEmpty() {
        val copies = listOf(entry(1, "4K") to mapOf(1 to listOf(episode(10, 1, 1))))
        assertEquals(emptyList<PlayerSource>(), episodeSourcesFrom(copies, 9, 1) { "u" })
        assertEquals(emptyList<PlayerSource>(), episodeSourcesFrom(copies, 1, 9) { "u" })
    }

    private val found = listOf(PlayerSource("4K", "u/1"), PlayerSource("FR", "u/2"))

    @Test
    fun withPlayingLeavesAListThatHasTheStreamAsItIs() {
        assertEquals(found, withPlaying(found, "u/2"))
    }

    @Test
    fun withPlayingPutsAMissingStreamFirst() {
        assertEquals(listOf(PlayerSource("Current", "u/9")) + found, withPlaying(found, "u/9"))
    }

    @Test
    fun withPlayingKeepsNothingFoundEmpty() {
        assertEquals(emptyList<PlayerSource>(), withPlaying(emptyList(), "u/9"))
    }
}
