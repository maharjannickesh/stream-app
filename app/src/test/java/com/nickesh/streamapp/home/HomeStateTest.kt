package com.nickesh.streamapp.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeStateTest {
    private fun start() = initialHomeState(slideCount = 6, popularCount = 10, nowMs = 0)

    private fun HomeState.tick(nowMs: Long) = reduce(this, HomeEvent.Tick(nowMs))

    private fun HomeState.focus(zone: Zone, thumb: Int = 0, nowMs: Long) =
        reduce(this, HomeEvent.Focus(zone, thumb, nowMs))

    private fun HomeState.step(delta: Int, nowMs: Long) = reduce(this, HomeEvent.SlideStep(delta, nowMs))

    private fun HomeState.resume(nowMs: Long) = reduce(this, HomeEvent.Resume(nowMs))

    private fun openPanel() = start().focus(Zone.ROW, thumb = 0, nowMs = 0).tick(3000)

    @Test
    fun menuOpen_holdsTheDwell_whichStartsOverOnceClosed() {
        val held = reduce(start().focus(Zone.ROW, thumb = 1, nowMs = 0), HomeEvent.MenuOpen(true))
        assertNull(held.thumbFocusedAtMs)
        assertFalse(held.tick(10_000).panelOpen)

        val closed = reduce(held.tick(10_000), HomeEvent.MenuOpen(false)).tick(11_000)
        assertFalse(closed.tick(13_999).panelOpen)
        assertTrue(closed.tick(14_000).panelOpen)
    }

    @Test
    fun initial_focusOnSlideshow() {
        val s = start()
        assertEquals(Zone.SLIDESHOW, s.zone)
        assertEquals(0, s.slide)
        assertEquals(0, s.thumb)
        assertNull(s.thumbFocusedAtMs)
        assertFalse(s.panelOpen)
    }

    @Test
    fun initial_noSlides_focusOnRow() {
        val s = initialHomeState(slideCount = 0, popularCount = 10, nowMs = 100)
        assertEquals(Zone.ROW, s.zone)
        assertEquals(100L, s.thumbFocusedAtMs)
        assertFalse(s.tick(3099).panelOpen)
        assertTrue(s.tick(3100).panelOpen)
        assertEquals(0, s.tick(20_000).slide)
    }

    @Test
    fun tick_advancesSlideAfter8000ms_andWraps() {
        var s = start().tick(8000)
        assertEquals(1, s.slide)
        for (i in 2..5) s = s.tick(8000L * i)
        assertEquals(5, s.slide)
        assertEquals(0, s.tick(48_000).slide)
    }

    @Test
    fun tick_at7999_doesNotAdvance() {
        assertEquals(0, start().tick(7999).slide)
    }

    @Test
    fun slideStep_resetsAdvanceTimer_andWraps() {
        val back = start().step(-1, nowMs = 5000)
        assertEquals(5, back.slide)
        assertEquals(5, back.tick(12_999).slide)
        assertEquals(0, back.tick(13_000).slide)
        assertEquals(0, back.step(1, nowMs = 6000).slide)
    }

    @Test
    fun dwell_opensPanelAt3000ms() {
        val s = start().focus(Zone.ROW, thumb = 2, nowMs = 1000).tick(4000)
        assertTrue(s.panelOpen)
        assertEquals(2, s.thumb)
    }

    @Test
    fun dwell_at2999_staysClosed() {
        assertFalse(start().focus(Zone.ROW, thumb = 2, nowMs = 1000).tick(3999).panelOpen)
    }

    @Test
    fun movingThumbBefore3000_restartsTimer() {
        val moved = start()
            .focus(Zone.ROW, thumb = 0, nowMs = 0)
            .focus(Zone.ROW, thumb = 1, nowMs = 2500)
        val early = moved.tick(3100)
        assertFalse(early.panelOpen)
        val later = early.tick(5500)
        assertTrue(later.panelOpen)
        assertEquals(1, later.thumb)
    }

    @Test
    fun fastTravel_neverOpensForStaleThumb() {
        var s = start()
        for (i in 0..5) s = s.focus(Zone.ROW, thumb = i, nowMs = i * 200L).tick(i * 200L)
        s = s.tick(3100)
        assertFalse(s.panelOpen)
        assertEquals(5, s.thumb)
        assertEquals(1000L, s.thumbFocusedAtMs)
    }

    @Test
    fun refocusingSameThumb_keepsTimer() {
        val s = start()
            .focus(Zone.ROW, thumb = 1, nowMs = 0)
            .focus(Zone.ROW, thumb = 1, nowMs = 2000)
        assertTrue(s.tick(3000).panelOpen)
    }

    @Test
    fun panelOpen_movingThumb_staysOpenImmediately() {
        val s = openPanel().focus(Zone.ROW, thumb = 1, nowMs = 3100)
        assertTrue(s.panelOpen)
        assertEquals(1, s.thumb)
    }

    @Test
    fun panelOpen_pausesAutoAdvance() {
        val open = openPanel()
        val later = open.tick(23_000)
        assertEquals(open.slide, later.slide)
        assertTrue(later.panelOpen)
    }

    @Test
    fun afterPanelCloses_slideGetsFullInterval() {
        val s = openPanel().tick(23_000).focus(Zone.SLIDESHOW, nowMs = 23_100)
        assertEquals(0, s.tick(30_999).slide)
        assertEquals(1, s.tick(31_000).slide)
    }

    private fun dismissedAtThumb2() = reduce(
        start().focus(Zone.ROW, thumb = 2, nowMs = 0).tick(3000),
        HomeEvent.ClosePanel,
    )

    @Test
    fun dwell_opensThePanelOnce() {
        val open = start().focus(Zone.ROW, thumb = 2, nowMs = 0).tick(3000)
        assertTrue(open.panelOpen)
        assertNull(open.dismissedThumb)
    }

    @Test
    fun closePanel_thenTicks_doNotReopenOnTheSameThumb() {
        var s = dismissedAtThumb2()
        assertEquals(Zone.ROW, s.zone)
        assertEquals(2, s.thumb)
        for (now in longArrayOf(3250, 6250, 9500, 20_000)) {
            s = s.tick(now)
            assertFalse(s.panelOpen)
            assertNull(s.thumbFocusedAtMs)
        }
    }

    @Test
    fun refocusingTheDismissedThumb_doesNotRearm() {
        val s = dismissedAtThumb2().focus(Zone.ROW, thumb = 2, nowMs = 4000)
        assertNull(s.thumbFocusedAtMs)
        assertFalse(s.tick(4000 + DWELL_MS).panelOpen)
    }

    @Test
    fun movingToADifferentThumb_rearmsTheDwell() {
        val s = dismissedAtThumb2().tick(10_000).focus(Zone.ROW, thumb = 3, nowMs = 11_000)
        assertNull(s.dismissedThumb)
        assertTrue(s.tick(11_000 + DWELL_MS).panelOpen)
    }

    @Test
    fun returningToTheRowFromTheSlideshow_rearmsTheDismissedThumb() {
        val s = dismissedAtThumb2()
            .focus(Zone.SLIDESHOW, nowMs = 4000)
            .focus(Zone.ROW, thumb = 2, nowMs = 5000)
        assertTrue(s.tick(5000 + DWELL_MS).panelOpen)
    }

    @Test
    fun rebind_clearsTheDismissal() {
        val s = dismissedAtThumb2().rebind(thumb = 2, nowMs = 4000)
        assertNull(s.dismissedThumb)
        assertTrue(s.tick(4000 + DWELL_MS).panelOpen)
    }

    @Test
    fun focusLeavingRow_closesPanel_andClearsDwell() {
        for (zone in listOf(Zone.MENU, Zone.SLIDESHOW)) {
            val s = openPanel().focus(Zone.ROW, thumb = 3, nowMs = 3100).focus(zone, nowMs = 3200)
            assertEquals(zone, s.zone)
            assertEquals(3, s.thumb)
            assertFalse(s.panelOpen)
            assertNull(s.thumbFocusedAtMs)
            assertFalse(s.tick(20_000).panelOpen)
        }
    }

    @Test
    fun dwellProgress_runsFromZeroToOne_onlyWhileDwelling() {
        val s = start().focus(Zone.ROW, thumb = 0, nowMs = 1000)
        assertEquals(0f, s.dwellProgress(1000), 0f)
        assertEquals(0.5f, s.dwellProgress(2500), 0.001f)
        assertEquals(1f, s.dwellProgress(9000), 0f)
        assertEquals(0f, s.dwellProgress(500), 0f)
        assertEquals(0f, start().dwellProgress(9000), 0f)
        assertEquals(0f, s.tick(4000).dwellProgress(4000), 0f)
    }

    @Test
    fun resume_thenMovingToADifferentThumb_rearmsTheDwell() {
        val s = start().focus(Zone.ROW, thumb = 2, nowMs = 0).resume(60_000)
            .focus(Zone.ROW, thumb = 3, nowMs = 61_000)
        assertTrue(s.tick(61_000 + DWELL_MS).panelOpen)
    }

    @Test
    fun resume_withOpenPanel_closesItAndDoesNotReopenOnSameThumb() {
        var s = start().focus(Zone.ROW, thumb = 2, nowMs = 0).tick(3000).resume(60_000)
        assertFalse(s.panelOpen)
        // The screen restores focus to the same poster on the way back.
        s = s.focus(Zone.ROW, thumb = 2, nowMs = 60_100)
        for (now in longArrayOf(60_250, 63_100, 66_000, 80_000)) {
            s = s.tick(now)
            assertFalse(s.panelOpen)
        }
    }

    @Test
    fun resume_midDwell_doesNotAutoOpen() {
        val s = start().focus(Zone.ROW, thumb = 2, nowMs = 0).resume(60_000)
        assertFalse(s.tick(60_000 + DWELL_MS).panelOpen)
    }

    @Test
    fun resume_inSlideshow_leavesDismissalUntouched() {
        assertNull(start().resume(60_000).dismissedThumb)
        val s = dismissedAtThumb2().focus(Zone.SLIDESHOW, nowMs = 4000)
        val resumed = s.resume(60_000)
        assertEquals(s.dismissedThumb, resumed.dismissedThumb)
        assertTrue(resumed.focus(Zone.ROW, thumb = 2, nowMs = 61_000).tick(61_000 + DWELL_MS).panelOpen)
    }

    @Test
    fun resume_givesTheSlideAFullInterval() {
        val s = start().resume(60_000)
        assertEquals(0, s.tick(60_250).slide)
        assertEquals(1, s.tick(68_000).slide)
    }

    @Test
    fun resume_startsNoDwellOutsideTheRow() {
        assertNull(start().resume(60_000).thumbFocusedAtMs)
    }

    private fun HomeState.rebind(
        slideCount: Int = 6,
        popularCount: Int = 10,
        slide: Int = this.slide,
        thumb: Int = this.thumb,
        nowMs: Long,
    ) = reduce(this, HomeEvent.Rebind(slideCount, popularCount, slide, thumb, nowMs))

    @Test
    fun rebind_updatesCountsAndClampsIndices() {
        val s = start().focus(Zone.ROW, thumb = 7, nowMs = 0)
            .rebind(slideCount = 3, popularCount = 5, slide = 9, thumb = 2, nowMs = 500)
        assertEquals(3, s.slideCount)
        assertEquals(5, s.popularCount)
        assertEquals(2, s.slide)
        assertEquals(2, s.thumb)
        assertEquals(Zone.ROW, s.zone)
        assertEquals(500L, s.thumbFocusedAtMs)
        assertEquals(500L, s.lastAdvanceMs)
    }

    @Test
    fun rebind_thumbPastEnd_clamps() {
        val s = start().focus(Zone.ROW, thumb = 7, nowMs = 0).rebind(popularCount = 3, nowMs = 100)
        assertEquals(2, s.thumb)
        val empty = s.rebind(slideCount = 0, popularCount = 0, nowMs = 200)
        assertEquals(0, empty.slide)
        assertEquals(0, empty.thumb)
        assertNull(empty.thumbFocusedAtMs)
    }

    @Test
    fun rebind_preservesZoneAndReduceMotion() {
        val s = initialHomeState(slideCount = 6, popularCount = 10, nowMs = 0, reduceMotion = true)
            .rebind(nowMs = 100)
        assertEquals(Zone.SLIDESHOW, s.zone)
        assertTrue(s.reduceMotion)
        assertNull(s.thumbFocusedAtMs)
    }

    @Test
    fun rebind_keepsAnOpenPanel_onlyWhileThereIsARow() {
        assertTrue(openPanel().rebind(nowMs = 4000).panelOpen)
        assertFalse(openPanel().rebind(popularCount = 0, nowMs = 4000).panelOpen)
    }

    @Test
    fun reduceMotion_tickNeverAdvances() {
        var s = initialHomeState(slideCount = 3, popularCount = 10, nowMs = 0, reduceMotion = true)
        for (i in 1..5) s = s.tick(ADVANCE_MS * i)
        assertEquals(0, s.slide)
    }

    @Test
    fun reduceMotion_false_stillAdvances() {
        val s = initialHomeState(slideCount = 3, popularCount = 10, nowMs = 0, reduceMotion = false)
        assertEquals(1, s.tick(ADVANCE_MS).slide)
    }
}
