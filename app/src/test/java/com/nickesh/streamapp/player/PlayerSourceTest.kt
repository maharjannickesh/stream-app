package com.nickesh.streamapp.player

import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.ProviderEntry
import com.nickesh.streamapp.data.TitleSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PlayerSourceTest {
    private fun entry(quality: String?, language: String?) =
        ProviderEntry(1, Kind.MOVIE, "X", 2, "2024", "mkv", quality, language)

    @Test
    fun labelJoinsQualityAndLanguage() {
        assertEquals("1080p EN", sourceLabel(entry("1080p", "EN")))
    }

    @Test
    fun labelUsesWhicheverIsKnown() {
        assertEquals("4K", sourceLabel(entry("4K", null)))
        assertEquals("FR", sourceLabel(entry(null, "FR")))
    }

    @Test
    fun labelFallsBackToTheRawName() {
        assertEquals("X", sourceLabel(entry(null, null)))
        assertEquals("X", sourceLabel(entry("", " ")))
    }

    @Test
    fun movieSourcesKeepsOrderWithEachCopysLabelAndUrl() {
        val title = PlayableTitle(
            TitleSummary(2, Kind.MOVIE, "X", null, null, null, emptyList(), null, null),
            listOf(entry("4K", null), entry(null, "FR")),
        )
        assertEquals(
            listOf(PlayerSource("4K", "u/4K"), PlayerSource("FR", "u/null")),
            movieSources(title) { "u/${it.quality}" },
        )
    }

    @Test
    fun toStringLeavesOutTheUrl() {
        assertFalse("secret" in PlayerSource("EN", "http://h/movie/u/secret/1.mkv").toString())
    }
}
