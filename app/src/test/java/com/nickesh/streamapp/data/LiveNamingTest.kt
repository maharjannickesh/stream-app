package com.nickesh.streamapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveNamingTest {
    @Test
    fun region_readsThePrefix() {
        assertEquals("UK" to "SKY CINEMA ᴴᴰ/ᴿᴬᵂ", LiveNaming.region("UK| SKY CINEMA ᴴᴰ/ᴿᴬᵂ"))
        assertEquals("4K" to "ᵁᴴᴰ", LiveNaming.region("4K| ᵁᴴᴰ"))
        assertEquals("US" to "NEWS", LiveNaming.region("  us : NEWS "))
        assertEquals("ASIA" to "INDIA", LiveNaming.region("ASIA| INDIA"))
    }

    @Test
    fun region_promotesAsiaNepalToItsOwnSection() {
        assertEquals("NEPAL" to "NEPAL", LiveNaming.region("ASIA| NEPAL"))
        assertEquals("NEPAL" to "NEPAL", LiveNaming.region("asia| Nepal ᴴᴰ"))
    }

    @Test
    fun region_withoutPrefix_isOther() {
        assertEquals("OTHER" to "NoPrefixName", LiveNaming.region(" NoPrefixName "))
    }

    @Test
    fun clean_stripsDecorationAndCodecWords() {
        assertEquals("SKY CINEMA", LiveNaming.clean("SKY CINEMA ᴴᴰ/ᴿᴬᵂ"))
        assertEquals("NEWS", LiveNaming.clean("NEWS ʰᵉᵛᶜ"))
        assertEquals("SPORTS", LiveNaming.clean("◉ SPORTS ⁶⁰ᶠᵖˢ ☼ ●"))
        assertEquals("MOVIES", LiveNaming.clean("MOVIES HD/RAW (4K) hevc FHD uhd 8K VIP 60fps"))
        assertEquals("HDTV CHANNEL 24/7", LiveNaming.clean("HDTV  CHANNEL 24/7"))
    }

    @Test
    fun contentType_bucketsByKeyword() {
        assertEquals("Sports", LiveNaming.contentType("SKY SPORTS"))
        assertEquals("Movies", LiveNaming.contentType("SKY CINEMA"))
        assertEquals("News", LiveNaming.contentType("BBC NEWS"))
        assertEquals("Kids", LiveNaming.contentType("KIDS"))
        assertEquals("Documentary", LiveNaming.contentType("DOCUMENTARY"))
        assertEquals("Music", LiveNaming.contentType("Music"))
        assertEquals("Entertainment", LiveNaming.contentType("ENTERTAINMENT"))
        assertEquals("General", LiveNaming.contentType("GENERAL"))
    }

    @Test
    fun contentType_firstBucketWins() {
        assertEquals("Sports", LiveNaming.contentType("SPORTS NEWS"))
        assertEquals("Kids", LiveNaming.contentType("KIDS MOVIES"))
        assertEquals("Entertainment", LiveNaming.contentType("GENERAL ENTERTAINMENT"))
    }

    @Test
    fun isSeparator_matchesHeadingAndDecorationRows() {
        assertTrue(LiveNaming.isSeparator("##### NEPAL #####"))
        assertTrue(LiveNaming.isSeparator("####### NEWS #######"))
        assertTrue(LiveNaming.isSeparator(" ### ### "))
        assertTrue(LiveNaming.isSeparator("●●● ☼ ==="))
    }

    @Test
    fun isSeparator_keepsChannels() {
        assertFalse(LiveNaming.isSeparator("NP: HIMALAYA TV"))
        assertFalse(LiveNaming.isSeparator("UK: SKY NEWS HD"))
        assertFalse(LiveNaming.isSeparator("#1 MUSIC"))
    }

    @Test
    fun flag_mapsKnownRegions() {
        assertEquals("🇺🇸", LiveNaming.flag("US"))
        assertEquals("🇬🇧", LiveNaming.flag("UK"))
        assertEquals("🇳🇵", LiveNaming.flag("NEPAL"))
        assertEquals("🌐", LiveNaming.flag("ASIA"))
        assertEquals("🌐", LiveNaming.flag("ZZ"))
    }

    @Test
    fun defaultRegions() {
        assertEquals(listOf("US", "UK", "NEPAL"), DEFAULT_LIVE_REGIONS)
    }
}
