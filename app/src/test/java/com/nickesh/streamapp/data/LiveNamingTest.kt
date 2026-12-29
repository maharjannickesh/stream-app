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
    fun clean_stripsVariationSelectorsAndSymbols() {
        assertEquals("HULU NETWORK", LiveNaming.clean("\uFE0FHULU NETWORK"))
        assertEquals("LIVE EVENTS", LiveNaming.clean("▶ LIVE ⚽\uFE0F EVENTS ▼ ⎋"))
    }

    @Test
    fun contentType_knowsLeaguesAndSports() {
        listOf(
            "NHL", "MLB NETWORK", "FORMULA 1", "UEFA CHAMPIONS LEAGUE", "GOLF CHANNEL", "MLS",
            "NCAAF", "NCAAB", "SOCCER", "TENNIS", "RUGBY", "F1 TV", "NFL", "NBA", "NHLPPV",
        ).forEach { assertEquals(it, "Sports", LiveNaming.contentType(it)) }
    }

    @Test
    fun contentType_shortLeagueNamesMatchWholeWordsOnly() {
        assertEquals("General", LiveNaming.contentType("SUNBATHING"))
        assertEquals("General", LiveNaming.contentType("CF1X"))
        assertEquals("Entertainment", LiveNaming.contentType("GENERAL ENTERTAINMENT"))
    }

    @Test
    fun contentType_movies() {
        listOf("HBO MOVIES", "SKY CINEMA", "MOVIEPLEX", "FILM4")
            .forEach { assertEquals(it, "Movies", LiveNaming.contentType(it)) }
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
        assertTrue(LiveNaming.isSeparator("## NOW TV SPORT ##"))
        assertTrue(LiveNaming.isSeparator("### UK GENERAL ###"))
        assertTrue(LiveNaming.isSeparator("#### DOCUMENTARY ####"))
        assertTrue(LiveNaming.isSeparator(" ## NOW TV SPORT ᴴᴰ/ᴿᴬᵂ ## "))
    }

    @Test
    fun isSeparator_keepsChannels() {
        assertFalse(LiveNaming.isSeparator("NP: HIMALAYA TV"))
        assertFalse(LiveNaming.isSeparator("UK: SKY NEWS HD"))
        assertFalse(LiveNaming.isSeparator("#1 MUSIC"))
        assertFalse(LiveNaming.isSeparator("CHANNEL #2"))
    }

    @Test
    fun flag_mapsKnownRegions() {
        assertEquals("🇺🇸", LiveNaming.flag("US"))
        assertEquals("🇬🇧", LiveNaming.flag("UK"))
        assertEquals("🇳🇵", LiveNaming.flag("NEPAL"))
        assertEquals("🇦🇷", LiveNaming.flag("AR"))
        assertEquals("🌏", LiveNaming.flag("ASIA"))
        assertEquals("🌐", LiveNaming.flag("OTHER"))
    }

    @Test
    fun flag_isComputedForAnyTwoLetterCode() {
        assertEquals("🇯🇵", LiveNaming.flag("JP"))
        assertEquals("🇧🇷", LiveNaming.flag("BR"))
    }

    @Test
    fun flag_prefersWhatTheProviderMeans() {
        assertEquals("🇬🇧", LiveNaming.flag("UK"))
        assertEquals("🇦🇫", LiveNaming.flag("AG"))
        assertEquals("🇹🇼", LiveNaming.flag("TN"))
        assertEquals("🇳🇵", LiveNaming.flag("NEPAL"))
    }

    @Test
    fun flag_isAGlobeForWhatIsNotTwoLetters() {
        assertEquals("🌐", LiveNaming.flag("XYZ"))
        assertEquals("🌐", LiveNaming.flag("4K"))
        assertEquals("🌐", LiveNaming.flag(""))
    }

    @Test
    fun flag_mapsTheSmallerCountries() {
        assertEquals(
            listOf("🇦🇱", "🇩🇰", "🇬🇷", "🇳🇴", "🇵🇹", "🇧🇪"),
            listOf("AL", "DK", "GR", "NO", "PT", "BE").map(LiveNaming::flag),
        )
    }

    @Test
    fun regionNames_areFullNamesOrElseTheCode() {
        assertEquals("United States", RegionNames.of("US"))
        assertEquals("Argentina", RegionNames.of("AR"))
        assertEquals("Belgium", RegionNames.of("BE"))
        assertEquals("Albania", RegionNames.of("AL"))
        assertEquals("ZZ", RegionNames.of("ZZ"))
    }

    @Test
    fun defaultRegions() {
        assertEquals(listOf("US", "UK", "NEPAL"), DEFAULT_LIVE_REGIONS)
    }
}
