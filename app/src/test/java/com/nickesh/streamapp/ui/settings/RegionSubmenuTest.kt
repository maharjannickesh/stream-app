package com.nickesh.streamapp.ui.settings

import com.nickesh.streamapp.data.Continent
import com.nickesh.streamapp.data.Region
import com.nickesh.streamapp.data.groupByContinent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RegionSubmenuTest {
    private fun region(code: String) = Region(code, code, categoryCount = 1, channelCount = null)

    private val groups = groupByContinent(listOf("US", "CA", "FR", "DE", "NEPAL").map(::region))

    @Test
    fun `a continent with one region on and another off starts expanded`() {
        assertEquals(setOf(Continent.AMERICAS), initiallyExpandedContinents(groups, setOf("US")))
    }

    @Test
    fun `a continent with every region off starts collapsed`() {
        val expanded = initiallyExpandedContinents(groups, setOf("US"))

        assertFalse(Continent.EUROPE in expanded)
    }

    @Test
    fun `with no region on every continent starts collapsed`() {
        assertEquals(emptySet<Continent>(), initiallyExpandedContinents(groups, emptySet()))
    }

    @Test
    fun `only the continents with a region on start expanded`() {
        assertEquals(
            setOf(Continent.EUROPE, Continent.ASIA),
            initiallyExpandedContinents(groups, setOf("DE", "NEPAL")),
        )
    }
}
