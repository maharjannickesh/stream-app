package com.nickesh.streamapp.title

import com.nickesh.streamapp.data.EpisodeMeta
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.ProviderEntry
import com.nickesh.streamapp.data.ProviderEpisode
import com.nickesh.streamapp.data.TitleDetails
import com.nickesh.streamapp.data.TitleSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TitleLogicTest {
    private fun episode(number: Int) = ProviderEpisode(100 + number, 1, number, "Provider $number", "mkv")

    private fun meta(number: Int) = EpisodeMeta(number, "Meta $number", null, 50, null)

    private fun details(
        kind: Kind = Kind.MOVIE,
        year: String? = "2024",
        genres: List<String> = listOf("Action", "Drama"),
        rating: Double? = 7.6,
        runtimeMin: Int? = 128,
        seasonCount: Int? = null,
    ) = TitleDetails(
        summary = TitleSummary(1, kind, "Title", year, null, rating, genres, null, null),
        runtimeMin = runtimeMin,
        seasonCount = seasonCount,
        logoUrl = null,
        trailerYoutubeKey = null,
        cast = emptyList(),
    )

    private fun entry(quality: String?, language: String?) =
        ProviderEntry(5, Kind.MOVIE, "raw", 1, "2024", "mkv", quality, language)

    @Test
    fun mergeEpisodes_keepsProviderEpisodesWithoutMeta() {
        val merged = TitleLogic.mergeEpisodes(listOf(episode(1), episode(2)), listOf(meta(2)))
        assertEquals(
            listOf(EpisodeItem(episode(1), null), EpisodeItem(episode(2), meta(2))),
            merged,
        )
    }

    @Test
    fun mergeEpisodes_dropsMetaWithoutProviderEpisode() {
        val merged = TitleLogic.mergeEpisodes(listOf(episode(2)), listOf(meta(1), meta(2), meta(3)))
        assertEquals(listOf(EpisodeItem(episode(2), meta(2))), merged)
    }

    @Test
    fun runtimeText_formats() {
        assertEquals("2h 08m", TitleLogic.runtimeText(128))
        assertEquals("52m", TitleLogic.runtimeText(52))
        assertEquals("1h 00m", TitleLogic.runtimeText(60))
        assertNull(TitleLogic.runtimeText(null))
        assertNull(TitleLogic.runtimeText(0))
    }

    @Test
    fun factsLine_movie() {
        assertEquals(
            "2024 · 2h 08m · Action · ★ 7.6 · 4K · EN",
            TitleLogic.factsLine(details(), entry("4K", "EN")),
        )
    }

    @Test
    fun factsLine_seriesShowsSeasonsNotEpisodeRuntime() {
        assertEquals(
            "2024 · 3 seasons · Action · ★ 7.6",
            TitleLogic.factsLine(details(Kind.SERIES, runtimeMin = 52, seasonCount = 3), null),
        )
        assertEquals(
            "2024 · 1 season · Action · ★ 7.6",
            TitleLogic.factsLine(details(Kind.SERIES, seasonCount = 1), null),
        )
    }

    @Test
    fun factsLine_skipsMissingParts() {
        assertEquals(
            "2024 · Action · EN",
            TitleLogic.factsLine(details(runtimeMin = null, rating = null), entry(null, "EN")),
        )
        assertEquals(
            "",
            TitleLogic.factsLine(
                details(year = null, genres = emptyList(), rating = null, runtimeMin = null),
                null,
            ),
        )
    }

    @Test
    fun firstSeason_isTheLowestNumberedOne() {
        assertEquals(1, TitleLogic.firstSeason(listOf(2, 3, 1)))
        assertEquals(24, TitleLogic.firstSeason(listOf(24, 25)))
        // Season 0 holds specials: passed over while there is anything else.
        assertEquals(2, TitleLogic.firstSeason(listOf(0, 2)))
        assertEquals(0, TitleLogic.firstSeason(listOf(0)))
    }
}
