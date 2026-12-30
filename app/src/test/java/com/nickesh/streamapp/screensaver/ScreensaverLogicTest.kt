package com.nickesh.streamapp.screensaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreensaverLogicTest {
    private fun starts(
        now: Long = 200_000,
        last: Long = 0,
        playing: Boolean = false,
        trending: Boolean = true,
        active: Boolean = false,
    ) = shouldStartScreensaver(now, last, SCREENSAVER_IDLE_MS, playing, trending, active)

    @Test
    fun idleTimeIsThreeMinutes() {
        assertEquals(180_000L, SCREENSAVER_IDLE_MS)
    }

    @Test
    fun startsExactlyAtTheThreshold() {
        assertFalse(starts(now = 180_999, last = 1000))
        assertTrue(starts(now = 181_000, last = 1000))
    }

    @Test
    fun neverStartsWhilePlaying() {
        assertFalse(starts(playing = true))
    }

    @Test
    fun needsSomethingTrending() {
        assertFalse(starts(trending = false))
    }

    @Test
    fun doesNotStartTwice() {
        assertFalse(starts(active = true))
    }

    @Test
    fun slideIndexAdvancesAndWraps() {
        assertEquals(1, nextSlideIndex(0, 3))
        assertEquals(0, nextSlideIndex(2, 3))
    }

    @Test
    fun slideIndexIsSafeWithOneOrNoSlides() {
        assertEquals(0, nextSlideIndex(0, 1))
        assertEquals(0, nextSlideIndex(0, 0))
        assertEquals(0, nextSlideIndex(4, -1))
    }
}
