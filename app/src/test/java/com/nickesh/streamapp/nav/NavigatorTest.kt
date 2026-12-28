package com.nickesh.streamapp.nav

import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.TitleSummary
import com.nickesh.streamapp.home.MenuItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavigatorTest {
    private val title = Screen.Title(
        PlayableTitle(
            TitleSummary(1, Kind.MOVIE, "A", null, null, null, emptyList(), null, null),
            emptyList(),
        ),
    )
    private val player = Screen.Player("http://example.invalid/a", "A", resume = null)

    @Test
    fun selectSection_leavesOnlyThatSection() {
        val navigator = Navigator()
        navigator.push(title)

        navigator.selectSection(MenuItem.SERVICES)

        assertEquals(listOf(Screen.Placeholder(MenuItem.SERVICES)), navigator.stack.value)
    }

    @Test
    fun selectSection_home_leavesOnlyHome() {
        val navigator = Navigator()
        navigator.selectSection(MenuItem.SERVICES)

        navigator.selectSection(MenuItem.HOME)

        assertEquals(listOf(Screen.Home), navigator.stack.value)
    }

    @Test
    fun popping_titleAndPlayer_returnsToTheSection() {
        val navigator = Navigator()
        navigator.selectSection(MenuItem.SEARCH)
        navigator.push(title)
        navigator.push(player)

        navigator.pop()
        navigator.pop()

        assertEquals(listOf(Screen.Placeholder(MenuItem.SEARCH)), navigator.stack.value)
    }

    @Test
    fun sectionOf_isNullForStackedScreens() {
        assertEquals(MenuItem.HOME, sectionOf(Screen.Home))
        assertEquals(MenuItem.LIVE_TV, sectionOf(Screen.Placeholder(MenuItem.LIVE_TV)))
        assertNull(sectionOf(title))
        assertNull(sectionOf(player))
    }

    @Test
    fun selectSection_settings_stacksOverTheSection() {
        val navigator = Navigator()
        navigator.selectSection(MenuItem.SERVICES)

        navigator.selectSection(MenuItem.SETTINGS)
        navigator.selectSection(MenuItem.SETTINGS)

        assertEquals(
            listOf(Screen.Placeholder(MenuItem.SERVICES), Screen.Settings),
            navigator.stack.value,
        )
        assertNull(sectionOf(Screen.Settings))
    }
}
