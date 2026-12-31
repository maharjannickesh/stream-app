package com.nickesh.streamapp.nav

import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.TitleSummary
import com.nickesh.streamapp.home.MenuItem
import com.nickesh.streamapp.player.PlaybackExtras
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
    fun menu_hasTheFourSectionsAndSettings() {
        assertEquals(
            listOf("HOME", "MOVIES", "SERIES", "LIVE_TV", "SETTINGS"),
            MenuItem.entries.map { it.name },
        )
    }

    @Test
    fun selectSection_leavesOnlyThatSection() {
        val navigator = Navigator()
        navigator.push(title)

        navigator.selectSection(MenuItem.LIVE_TV)

        assertEquals(listOf(Screen.Live), navigator.stack.value)
    }

    @Test
    fun selectSection_home_leavesOnlyHome() {
        val navigator = Navigator()
        navigator.selectSection(MenuItem.LIVE_TV)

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

        assertEquals(listOf(Screen.Live), navigator.stack.value)
    }

    @Test
    fun sectionOf_isNullForStackedScreens() {
        assertEquals(MenuItem.HOME, sectionOf(Screen.Home))
        assertEquals(MenuItem.LIVE_TV, sectionOf(Screen.Live))
        assertNull(sectionOf(title))
        assertNull(sectionOf(player))
    }

    @Test
    fun selectSection_settings_stacksOverTheSection() {
        val navigator = Navigator()
        navigator.selectSection(MenuItem.LIVE_TV)

        navigator.selectSection(MenuItem.SETTINGS)
        navigator.selectSection(MenuItem.SETTINGS)

        assertEquals(
            listOf(Screen.Live, Screen.Settings),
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
    fun openGenre_staysInTheSection_andPopReturnsToIt() {
        val navigator = Navigator()
        navigator.selectSection(MenuItem.MOVIES)

        navigator.openGenre(Kind.MOVIE, 27, "Horror")

        assertEquals(Screen.Genre(Kind.MOVIE, 27, "Horror"), navigator.stack.value.last())
        assertEquals(MenuItem.MOVIES, sectionOf(navigator.stack.value.last()))
        assertTrue(navigator.pop())
        assertEquals(listOf(Screen.Category(Kind.MOVIE)), navigator.stack.value)
    }

    /** A link to what is already playing must still make a new player, which starts playing. */
    @Test
    fun playFromLink_isANewPlayerEveryTime_overHome() {
        val navigator = Navigator()
        navigator.selectSection(MenuItem.LIVE_TV)

        navigator.playFromLink(player.url, player.label, resume = null)
        val first = navigator.stack.value
        navigator.playFromLink(player.url, player.label, resume = null)
        val second = navigator.stack.value

        assertEquals(listOf(Screen.Home, second.last()), second)
        assertNotEquals(
            (first.last() as Screen.Player).request,
            (second.last() as Screen.Player).request,
        )
        assertNotEquals(player.request, (first.last() as Screen.Player).request)
    }

    @Test
    fun pop_leavesACategoryBaseInPlace() {
        val navigator = Navigator()
        navigator.selectSection(MenuItem.MOVIES)

        assertFalse(navigator.pop())
        assertEquals(listOf(Screen.Category(Kind.MOVIE)), navigator.stack.value)
    }

    @Test
    fun push_samePlayerWithAnotherExtrasLoader_stacksItOnce() {
        val navigator = Navigator()

        navigator.push(player.copy(extrasLoader = { PlaybackExtras(emptyList(), null) }))
        navigator.push(player.copy(extrasLoader = { PlaybackExtras(listOf(), null) }))

        assertEquals(2, navigator.stack.value.size)
    }

    @Test
    fun replaceTop_swapsTheTopScreen_andPopStillReturnsToTheOneBelow() {
        val navigator = Navigator()
        navigator.push(title)
        navigator.push(player)
        val next = Screen.Player("http://example.invalid/b", "B", resume = null)

        navigator.replaceTop(next)
        assertEquals(listOf(Screen.Home, title, next), navigator.stack.value)
        navigator.pop()

        assertEquals(listOf(Screen.Home, title), navigator.stack.value)
    }
}
