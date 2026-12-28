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

    @Test
    fun prefixOutsideTheLanguageCodes_isPartOfTheTitle() {
        listOf("Up - The Movie", "Us| Extended", "Mr - Nobody", "Ex - Machina").forEach {
            assertNull(it, NameTags.language(it))
            assertEquals(it, NameTags.cleanTitle(it))
        }
        assertEquals("Up - The Movie", NameTags.cleanTitle("Up - The Movie (2009) 4K"))
    }

    /** IT is Italian as well as a title; the collision is accepted rather than special-cased. */
    @Test
    fun itPrefix_readsAsItalian() {
        assertEquals("IT", NameTags.language("It - Chapter Two"))
        assertEquals("Chapter Two", NameTags.cleanTitle("It - Chapter Two"))
    }

    @Test
    fun titleKeepingPrefix_stripsYearAndQualityOnly() {
        assertEquals("It - Chapter Two", NameTags.titleKeepingPrefix("It - Chapter Two (2019) 4K"))
        assertEquals("EN - Dune", NameTags.titleKeepingPrefix("EN - Dune (2021) 4K"))
        assertEquals("Heat", NameTags.titleKeepingPrefix("4K| Heat [UHD] (1995)"))
    }
}
