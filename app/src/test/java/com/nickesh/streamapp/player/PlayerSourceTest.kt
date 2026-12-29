package com.nickesh.streamapp.player

import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.ProviderEntry
import com.nickesh.streamapp.data.ProviderEpisode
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
    fun episodeLabelIsItsName() {
        assertEquals("Pilot", sourceLabel(ProviderEpisode(5, 1, 1, "Pilot", "mkv")))
    }

    @Test
    fun toStringLeavesOutTheUrl() {
        assertFalse("secret" in PlayerSource("EN", "http://h/movie/u/secret/1.mkv").toString())
    }
}
