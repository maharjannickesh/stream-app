package com.nickesh.streamapp.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultSourceTest {
    private fun entry(id: Int, quality: String?, language: String?) =
        ProviderEntry(id, Kind.MOVIE, "Dune", 100, null, null, quality, language)

    @Test
    fun defaultSource_englishBeatsHigherQuality() {
        val sources = listOf(entry(1, "1080p", "ES"), entry(2, "1080p", "FR"), entry(3, "720p", "EN"))
        assertEquals(3, defaultSource(sources, null).id)
    }

    @Test
    fun defaultSource_withoutEnglish_takesSpanish() {
        val sources = listOf(entry(1, "1080p", "FR"), entry(2, "720p", "ES"))
        assertEquals(2, defaultSource(sources, null).id)
    }

    @Test
    fun defaultSource_takesFrenchOverOthers() {
        val sources = listOf(entry(1, "4K", null), entry(2, "1080p", "DE"), entry(3, "SD", "FR"))
        assertEquals(3, defaultSource(sources, null).id)
    }

    @Test
    fun defaultSource_noRecognizedLanguage_isThePreferredSource() {
        val sources = listOf(entry(1, "4K", "DE"), entry(2, "1080p", null), entry(3, "720p", "IT"))
        for (cap in listOf(null, "4K", "1080p", "720p", "SD")) {
            assertEquals(preferredSource(sources, cap), defaultSource(sources, cap))
        }
    }

    @Test
    fun defaultSource_capsQualityWithinTheLanguage() {
        val sources = listOf(entry(1, "4K", "EN"), entry(2, "1080p", "ES"), entry(3, "1080p", "EN"))
        assertEquals(3, defaultSource(sources, "1080p").id)
    }

    @Test
    fun languageRank_ordersEnglishSpanishFrenchThenTheRest() {
        listOf("EN", "en", "English").forEach { assertEquals(it, 0, languageRank(it)) }
        listOf("ES", "spa").forEach { assertEquals(it, 1, languageRank(it)) }
        listOf("FR", "French").forEach { assertEquals(it, 2, languageRank(it)) }
        listOf("DE", null, "").forEach { assertEquals("$it", 3, languageRank(it)) }
    }
}
