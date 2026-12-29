package com.nickesh.streamapp.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceSwitchTest {
    private val a = PlayerSource("1080p", "http://h/a")
    private val b = PlayerSource("4K", "http://h/b")

    @Test
    fun noButtonWithoutAChoice() {
        assertFalse(shouldShowSourcesButton(emptyList()))
        assertFalse(shouldShowSourcesButton(listOf(a)))
        assertTrue(shouldShowSourcesButton(listOf(a, b)))
    }

    @Test
    fun marksTheSourcePlaying() {
        assertEquals(1, currentSourceIndex(listOf(a, b), b.url))
    }

    @Test
    fun marksNoneWhenTheUrlIsNotListed() {
        assertEquals(-1, currentSourceIndex(listOf(a, b), "http://h/other"))
        assertEquals(-1, currentSourceIndex(emptyList(), a.url))
    }

    @Test
    fun marksOnlyOneOfTwoWithTheSameUrl() {
        assertEquals(0, currentSourceIndex(listOf(a, a.copy(label = "again")), a.url))
    }

    @Test
    fun pickingTheSourcePlayingIsNoSwitch() {
        assertFalse(isSwitch(a.url, a))
        assertTrue(isSwitch(a.url, b))
    }
}
