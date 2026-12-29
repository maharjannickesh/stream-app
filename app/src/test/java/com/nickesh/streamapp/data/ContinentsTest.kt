package com.nickesh.streamapp.data

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class ContinentsTest {
    private fun assertContinent(continent: Continent, vararg codes: String) =
        codes.forEach { assertEquals(it, continent, continentOf(it)) }

    @Test
    fun continentOf_isoCodes() {
        assertContinent(Continent.AMERICAS, "US", "AR", "CA", "BR")
        assertContinent(Continent.EUROPE, "GB", "DE", "TR")
        assertContinent(Continent.ASIA, "NP", "IN", "JP")
        assertContinent(Continent.AFRICA, "EG", "ZA")
        assertContinent(Continent.OCEANIA, "AU", "NZ")
    }

    @Test
    fun continentOf_middleEastIsBrokenOutOfAsia() = assertContinent(
        Continent.MIDDLE_EAST,
        "SA", "AE", "QA", "KW", "OM", "IL", "JO", "LB", "IQ", "IR", "SY", "YE", "PS",
    )

    @Test
    fun continentOf_theAppsOwnCodes() {
        assertContinent(Continent.EUROPE, "UK")
        assertContinent(Continent.ASIA, "NEPAL", "ASIA")
        assertContinent(Continent.OTHER, "OTHER")
    }

    @Test
    fun continentOf_codesTheProviderUsesItsOwnWay() {
        // Afghanistan, Taiwan, Bosnia, Montenegro, Serbia, Latin America, Suriname, Kurdish, Africa.
        assertContinent(Continent.ASIA, "AG", "TN")
        assertContinent(Continent.EUROPE, "BH", "CG", "SR")
        assertContinent(Continent.AMERICAS, "LA", "SU")
        assertContinent(Continent.MIDDLE_EAST, "KU")
        assertContinent(Continent.AFRICA, "AFR")
        // Malaysia and Malta under one code.
        assertContinent(Continent.OTHER, "MA")
    }

    @Test
    fun continentOf_unknownOrMultiCountryCodesAreOther() =
        assertContinent(Continent.OTHER, "EXYU", "4K", "8K", "RX", "TS", "WT", "ZZ", "")

    @Test
    fun continentOf_placesEveryIsoCountry() {
        // The uninhabited ones, and the code the provider shares between two continents.
        val unplaced = setOf("AQ", "BV", "GS", "HM", "TF", "MA")
        val missing = Locale.getISOCountries()
            .filter { it !in unplaced && continentOf(it) == Continent.OTHER }

        assertEquals(emptyList<String>(), missing)
    }

    @Test
    fun groupByContinent_fixedOrder_onlyNonEmpty_countriesKeptInOrder() {
        val regions = listOf("EXYU", "UK", "NEPAL", "US", "DE", "SA", "AU", "EG", "CA")
            .map { Region(it, it, categoryCount = 1, channelCount = null) }

        val grouped = groupByContinent(regions)
            .map { (continent, found) -> continent to found.map { it.code } }

        assertEquals(
            listOf(
                Continent.AMERICAS to listOf("US", "CA"),
                Continent.EUROPE to listOf("UK", "DE"),
                Continent.ASIA to listOf("NEPAL"),
                Continent.MIDDLE_EAST to listOf("SA"),
                Continent.AFRICA to listOf("EG"),
                Continent.OCEANIA to listOf("AU"),
                Continent.OTHER to listOf("EXYU"),
            ),
            grouped,
        )
        val onlyUk = groupByContinent(regions.filter { it.code == "UK" })
        assertEquals(listOf(Continent.EUROPE), onlyUk.map { it.first })
        assertEquals(emptyList<Any>(), groupByContinent(emptyList()))
    }
}
