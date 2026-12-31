package com.nickesh.streamapp.ui

import androidx.compose.ui.focus.FocusRequester
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CardMenuTest {
    private val items = listOf(CardMenuItem("Remove") {})

    @Test
    fun showsThenDismisses() {
        val menu = CardMenuController()
        assertNull(menu.request)
        menu.show("Dune", items)
        assertEquals("Dune", menu.request?.title)
        assertEquals(items, menu.request?.items)
        menu.dismiss()
        assertNull(menu.request)
    }

    @Test
    fun nothingOpensWithoutItems() {
        val menu = CardMenuController()
        menu.show("Dune", emptyList())
        assertNull(menu.request)
    }

    @Test
    fun takesTheLongPressedCardToReturnTo() {
        val card = FocusRequester()
        longPressOrigin = card
        val menu = CardMenuController()
        menu.show("Dune", items)
        assertSame(card, menu.returnFocus)
        assertNull(longPressOrigin)
    }

    @Test
    fun heldOkIsSwallowedUntilPressedAfresh() {
        val gate = FreshPressGate()
        assertTrue(gate.swallows(keyDown = true, repeatCount = 3))
        assertTrue(gate.swallows(keyDown = false, repeatCount = 0))
        assertFalse(gate.swallows(keyDown = true, repeatCount = 0))
        assertFalse(gate.swallows(keyDown = false, repeatCount = 0))
    }
}
