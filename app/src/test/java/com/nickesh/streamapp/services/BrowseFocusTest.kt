package com.nickesh.streamapp.services

import com.nickesh.streamapp.data.CategoryHome
import com.nickesh.streamapp.data.GenreRail
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.TitleSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class BrowseFocusTest {
    private val title = PlayableTitle(
        TitleSummary(1, Kind.MOVIE, "Title", null, null, null, emptyList(), null, null),
        emptyList(),
    )

    private fun rail(id: Int) = GenreRail(id, "Rail $id", listOf(title))

    @Test
    fun `rows are the hero then the rails by id`() {
        val home = CategoryHome(listOf(title), listOf(rail(28), rail(35)))
        assertEquals(listOf(HERO_ROW, 28, 35), browseRowKeys(home))
    }

    @Test
    fun `without a hero the first row is a rail`() {
        assertEquals(listOf(28), browseRowKeys(CategoryHome(emptyList(), listOf(rail(28)))))
    }

    @Test
    fun `a saved row is found by key wherever it has moved, else the first row is used`() {
        assertEquals(2, rowIndex(35, listOf(HERO_ROW, 28, 35)))
        assertEquals(0, rowIndex(99, listOf(HERO_ROW, 28)))
        assertEquals(0, rowIndex(ON_NAV, listOf(HERO_ROW, 28)))
    }

    @Test
    fun `a swap leaves focus alone when the rows did not hold it`() {
        assertEquals(SwapFocus.KEEP, swapFocus(hadFocus = false, hasFocus = false, rowMoved = true))
        assertEquals(SwapFocus.KEEP, swapFocus(hadFocus = false, hasFocus = true, rowMoved = false))
    }

    @Test
    fun `a swap that removed the focused poster puts focus back`() {
        assertEquals(SwapFocus.REFOCUS, swapFocus(hadFocus = true, hasFocus = false, rowMoved = false))
        assertEquals(SwapFocus.REFOCUS, swapFocus(hadFocus = true, hasFocus = false, rowMoved = true))
    }

    @Test
    fun `a rail arriving above the focused one scrolls to it without moving focus`() {
        assertEquals(SwapFocus.SCROLL, swapFocus(hadFocus = true, hasFocus = true, rowMoved = true))
        assertEquals(SwapFocus.KEEP, swapFocus(hadFocus = true, hasFocus = true, rowMoved = false))
    }
}
