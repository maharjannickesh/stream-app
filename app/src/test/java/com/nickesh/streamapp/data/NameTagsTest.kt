package com.nickesh.streamapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NameTagsTest {
    @Test
    fun taggedName_yieldsQualityLanguageAndCleanTitle() {
        val name = "EN - Dune (2021) 4K"

        assertEquals("4K", NameTags.quality(name))
        assertEquals("EN", NameTags.language(name))
        assertEquals("Dune", NameTags.cleanTitle(name))
    }

    @Test
    fun plainName_hasNoTags() {
        assertNull(NameTags.quality("Dune"))
        assertNull(NameTags.language("Dune"))
        assertEquals("Dune", NameTags.cleanTitle("Dune"))
    }

    @Test
    fun quality_recognisesEveryToken() {
        mapOf(
            "4K" to listOf("A 4K", "A UHD", "A 2160p"),
            "1080p" to listOf("A FHD", "A [1080p]"),
            "720p" to listOf("A HD", "A 720"),
            "SD" to listOf("A SD", "A (480p)"),
        ).forEach { (quality, names) ->
            names.forEach { assertEquals(it, quality, NameTags.quality(it)) }
        }
    }

    @Test
    fun quality_ignoresTokensInsideWords() {
        assertNull(NameTags.quality("Birdshot 14800"))
        assertEquals("Birdshot 14800", NameTags.cleanTitle("Birdshot 14800"))
    }

    @Test
    fun language_readsPipePrefix_andUpperCases() {
        assertEquals("FR", NameTags.language("fr| Amelie"))
        assertEquals("Amelie", NameTags.cleanTitle("fr| Amelie"))
    }

    @Test
    fun hyphenatedTitles_andQualityPrefixes_areNotLanguages() {
        assertNull(NameTags.language("X-Men"))
        assertNull(NameTags.language("HD - Heat"))
        assertEquals("Heat", NameTags.cleanTitle("HD - Heat"))
        assertEquals("Heat", NameTags.cleanTitle("4K| Heat [UHD] (1995)"))
        assertEquals("X-Men", NameTags.cleanTitle("X-Men"))
    }
}
