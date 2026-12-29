package com.nickesh.streamapp.data

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class RegionNamesTest {
    @Test
    fun of_namesIsoCountries() {
        assertEquals("Japan", RegionNames.of("JP"))
        assertEquals("Brazil", RegionNames.of("BR"))
        assertEquals("South Korea", RegionNames.of("KR"))
        assertEquals("India", RegionNames.of("IN"))
        assertEquals("South Africa", RegionNames.of("ZA"))
        assertEquals("United States", RegionNames.of("US"))
    }

    @Test
    fun of_coversEveryIsoCode() {
        assertEquals(emptyList<String>(), Locale.getISOCountries().filter { RegionNames.of(it) == it })
    }

    @Test
    fun of_prefersWhatTheProviderMeans() {
        assertEquals("Afghanistan", RegionNames.of("AG"))
        assertEquals("Taiwan", RegionNames.of("TN"))
        assertEquals("United Kingdom", RegionNames.of("UK"))
        assertEquals("Nepal", RegionNames.of("NEPAL"))
        assertEquals("Latin America", RegionNames.of("LA"))
    }

    @Test
    fun of_unknownCodeStaysTheCode() {
        assertEquals("ZZ", RegionNames.of("ZZ"))
    }
}
