package com.nickesh.streamapp.nav

import com.nickesh.streamapp.home.MenuItem
import org.junit.Assert.assertEquals
import org.junit.Test

class NavigatorLiveTest {
    @Test
    fun selectSection_liveTv_leavesOnlyLive() {
        val navigator = Navigator()

        navigator.selectSection(MenuItem.LIVE_TV)

        assertEquals(listOf(Screen.Live), navigator.stack.value)
    }

    @Test
    fun sectionOf_liveScreens_isLiveTv() {
        listOf(
            Screen.Live,
            Screen.LiveCountries,
            Screen.LiveContinent("EUROPE"),
            Screen.LiveCountry("UK"),
            Screen.LiveSection("Sports"),
        ).forEach { assertEquals(MenuItem.LIVE_TV, sectionOf(it)) }
    }

    @Test
    fun openedLiveScreens_popBackToLive() {
        val navigator = Navigator()
        navigator.selectSection(MenuItem.LIVE_TV)

        navigator.openCountries()
        navigator.openCountry("UK")
        assertEquals(
            listOf(Screen.Live, Screen.LiveCountries, Screen.LiveCountry("UK")),
            navigator.stack.value,
        )
        navigator.pop()
        navigator.pop()
        navigator.openSection("Sports")
        assertEquals(listOf(Screen.Live, Screen.LiveSection("Sports")), navigator.stack.value)
        navigator.pop()

        assertEquals(listOf(Screen.Live), navigator.stack.value)
    }

    @Test
    fun countryDrillDown_popsOneLevelAtATime() {
        val navigator = Navigator()
        navigator.selectSection(MenuItem.LIVE_TV)

        navigator.openCountries()
        navigator.openContinent("EUROPE")
        navigator.openCountry("UK")
        assertEquals(
            listOf(
                Screen.Live,
                Screen.LiveCountries,
                Screen.LiveContinent("EUROPE"),
                Screen.LiveCountry("UK"),
            ),
            navigator.stack.value,
        )
        navigator.pop()
        assertEquals(Screen.LiveContinent("EUROPE"), navigator.stack.value.last())
        navigator.pop()
        assertEquals(Screen.LiveCountries, navigator.stack.value.last())
        navigator.pop()

        assertEquals(listOf(Screen.Live), navigator.stack.value)
    }

    @Test
    fun livePlayer_toString_hidesTheUrl() {
        val player = Screen.Player("http://example.invalid/secret", "A", resume = null, live = true)

        assertEquals("Player(label=A)", player.toString())
    }
}
