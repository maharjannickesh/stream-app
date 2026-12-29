package com.nickesh.streamapp.nav

import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.TitleSummary
import com.nickesh.streamapp.home.MenuItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

        navigator.selectSection(MenuItem.AI)

        assertEquals(listOf(Screen.Placeholder(MenuItem.AI)), navigator.stack.value)
    }

    @Test
    fun selectSection_home_leavesOnlyHome() {
        val navigator = Navigator()
        navigator.selectSection(MenuItem.AI)

        navigator.selectSection(MenuItem.HOME)

        assertEquals(listOf(Screen.Home), navigator.stack.value)
    }

    @Test
    fun popping_titleAndPlayer_returnsToTheSection() {
        val navigator = Navigator()
        navigator.selectSection(MenuItem.LIVE_TV)
        navigator.push(title)
        navigator.push(player)

        navigator.pop()
        navigator.pop()

        assertEquals(listOf(Screen.Placeholder(MenuItem.LIVE_TV)), navigator.stack.value)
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
        navigator.selectSection(MenuItem.AI)

        navigator.selectSection(MenuItem.SETTINGS)
        navigator.selectSection(MenuItem.SETTINGS)

        assertEquals(
            listOf(Screen.Placeholder(MenuItem.AI), Screen.Settings),
            navigator.stack.value,
        )
        assertNull(sectionOf(Screen.Settings))
    }

    @Test
    fun selectSection_movies_makesTheMovieCategoryTheBase() {
        val navigator = Navigator()
        navigator.push(title)

        navigator.selectSection(MenuItem.MOVIES)

        assertEquals(listOf(Screen.Category(Kind.MOVIE)), navigator.stack.value)
        assertEquals(MenuItem.MOVIES, sectionOf(navigator.stack.value.last()))
    }

    @Test
    fun selectSection_series_makesTheSeriesCategoryTheBase() {
        val navigator = Navigator()

        navigator.selectSection(MenuItem.SERIES)

        assertEquals(listOf(Screen.Category(Kind.SERIES)), navigator.stack.value)
        assertEquals(MenuItem.SERIES, sectionOf(navigator.stack.value.last()))
    }

    @Test
    fun openSearch_staysInTheSection_andPopReturnsToIt() {
        val navigator = Navigator()
        navigator.selectSection(MenuItem.SERIES)

        navigator.openSearch(Kind.SERIES)

        assertEquals(Screen.Search(Kind.SERIES), navigator.stack.value.last())
        assertEquals(MenuItem.SERIES, sectionOf(navigator.stack.value.last()))
        assertTrue(navigator.pop())
        assertEquals(listOf(Screen.Category(Kind.SERIES)), navigator.stack.value)
    }

    @Test
    fun openGenre_staysInTheSection_andPopReturnsToIt() {
        val navigator = Navigator()
        navigator.selectSection(MenuItem.MOVIES)

        navigator.openGenre(Kind.MOVIE, 27, "Horror")

        assertEquals(Screen.Genre(Kind.MOVIE, 27, "Horror"), navigator.stack.value.last())
        assertEquals(MenuItem.MOVIES, sectionOf(navigator.stack.value.last()))
        assertTrue(navigator.pop())
        assertEquals(listOf(Screen.Category(Kind.MOVIE)), navigator.stack.value)
    }

    @Test
    fun pop_leavesACategoryBaseInPlace() {
        val navigator = Navigator()
        navigator.selectSection(MenuItem.MOVIES)

        assertFalse(navigator.pop())
        assertEquals(listOf(Screen.Category(Kind.MOVIE)), navigator.stack.value)
    }
}
