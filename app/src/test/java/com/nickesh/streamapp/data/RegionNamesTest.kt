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

    // Every provider override, name and flag together, so a typo in any one is caught. These must
    // stay in step with Continents.providerCodes.
    @Test
    fun providerOverrides_nameAndFlagForEach() {
        val expected = listOf(
            Triple("UK", "United Kingdom", "🇬🇧"),
            Triple("NEPAL", "Nepal", "🇳🇵"),
            Triple("ASIA", "Asia", "🌏"),
            Triple("OTHER", "Other", "🌐"),
            Triple("AFR", "Africa", "🌍"),
            Triple("KU", "Kurdistan", "🌐"),
            Triple("AG", "Afghanistan", "🇦🇫"),
            Triple("BH", "Bosnia & Herzegovina", "🇧🇦"),
            Triple("TN", "Taiwan", "🇹🇼"),
            Triple("CG", "Montenegro", "🇲🇪"),
            Triple("SR", "Serbia", "🇷🇸"),
            Triple("SU", "Suriname", "🇸🇷"),
            Triple("LA", "Latin America", "🌎"),
            Triple("MA", "Malaysia & Malta", "🌐"),
        )
        expected.forEach { (code, name, flag) ->
            assertEquals("name of $code", name, RegionNames.of(code))
            assertEquals("flag of $code", flag, LiveNaming.flag(code))
        }
    }
}
