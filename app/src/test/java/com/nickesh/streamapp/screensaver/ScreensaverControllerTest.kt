package com.nickesh.streamapp.screensaver

import android.view.KeyEvent
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.TitleSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreensaverControllerTest {
    private var now = 0L
    private val saver = ScreensaverController(now = { now }, order = { it })

    private fun title(id: Int, backdrop: String? = "b$id", poster: String? = null) = PlayableTitle(
        TitleSummary(id, Kind.MOVIE, "T$id", "2026", null, null, emptyList(), poster, backdrop),
        emptyList(),
    )

    private val titles = listOf(title(1), title(2))

    private fun idleThenStart(list: List<PlayableTitle> = titles) {
        now += SCREENSAVER_IDLE_MS
        saver.maybeStart(isPlaying = false) { list }
    }

    private fun down(key: Int, repeat: Int = 0) = saver.onKey(key, isDown = true, repeat = repeat)

    private fun up(key: Int) = saver.onKey(key, isDown = false, repeat = 0)

    @Test
    fun startsAfterTheIdleTime() {
        now = SCREENSAVER_IDLE_MS - 1
        saver.maybeStart(isPlaying = false) { titles }
        assertFalse(saver.active)
        now = SCREENSAVER_IDLE_MS
        saver.maybeStart(isPlaying = false) { titles }
        assertTrue(saver.active)
        assertEquals(titles, saver.titles)
    }

    @Test
    fun doesNotAskForTrendingBeforeItIsIdle() {
        saver.maybeStart(isPlaying = false) { error("asked too soon") }
        assertFalse(saver.active)
    }

    @Test
    fun staysOffWhilePlayingOrWithNothingToShow() {
        now = SCREENSAVER_IDLE_MS
        saver.maybeStart(isPlaying = true) { titles }
        assertFalse(saver.active)
        saver.maybeStart(isPlaying = false) { emptyList() }
        assertFalse(saver.active)
        saver.maybeStart(isPlaying = false) { listOf(title(1, backdrop = null)) }
        assertFalse(saver.active)
    }

    @Test
    fun aPosterStandsInForAMissingBackdrop() {
        idleThenStart(listOf(title(1, backdrop = null, poster = "p")))
        assertTrue(saver.active)
    }

    @Test
    fun anyInteractionRestartsTheClock() {
        now = 100_000
        saver.interacted()
        now = SCREENSAVER_IDLE_MS
        saver.maybeStart(isPlaying = false) { titles }
        assertFalse(saver.active)
    }

    @Test
    fun theWakingPressIsConsumedToItsEnd() {
        idleThenStart()
        assertEquals(KeyOutcome.Consume, down(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertFalse(saver.active)
        assertEquals(KeyOutcome.Consume, down(KeyEvent.KEYCODE_DPAD_RIGHT, repeat = 1))
        assertEquals(KeyOutcome.Consume, up(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(KeyOutcome.Pass, down(KeyEvent.KEYCODE_DPAD_RIGHT))
    }

    @Test
    fun okOpensTheShownTitle() {
        idleThenStart()
        saver.advance()
        assertEquals(KeyOutcome.Open(titles[1]), down(KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse(saver.active)
        assertEquals(KeyOutcome.Consume, up(KeyEvent.KEYCODE_DPAD_CENTER))
    }

    @Test
    fun backOnlyDismisses() {
        idleThenStart()
        assertEquals(KeyOutcome.Consume, down(KeyEvent.KEYCODE_BACK))
        assertFalse(saver.active)
        assertEquals(KeyOutcome.Consume, up(KeyEvent.KEYCODE_BACK))
    }

    @Test
    fun aStrayReleaseIsConsumedAndLeavesItShowing() {
        idleThenStart()
        assertEquals(KeyOutcome.Consume, up(KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue(saver.active)
    }

    @Test
    fun enterAndButtonAOpenTheTitleToo() {
        for (key in listOf(
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BUTTON_A,
        )) {
            idleThenStart()
            assertEquals(KeyOutcome.Open(titles[0]), down(key))
            assertFalse(saver.active)
            up(key)
        }
    }

    @Test
    fun aLateReleaseAfterItStartsAgainIsConsumed() {
        idleThenStart()
        down(KeyEvent.KEYCODE_DPAD_UP)
        idleThenStart()
        assertEquals(KeyOutcome.Consume, up(KeyEvent.KEYCODE_DPAD_UP))
        assertTrue(saver.active)
    }

    @Test
    fun volumeDismissesButStillReachesTheSystem() {
        idleThenStart()
        assertEquals(KeyOutcome.Pass, down(KeyEvent.KEYCODE_VOLUME_UP))
        assertFalse(saver.active)
        assertEquals(KeyOutcome.Pass, up(KeyEvent.KEYCODE_VOLUME_UP))
    }

    @Test
    fun aNewPressAfterALostKeyUpIsNotSwallowed() {
        idleThenStart()
        down(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(KeyOutcome.Pass, down(KeyEvent.KEYCODE_DPAD_CENTER))
    }

    @Test
    fun keysPassWhenItIsNotShowingAndRestartTheClock() {
        now = SCREENSAVER_IDLE_MS
        assertEquals(KeyOutcome.Pass, down(KeyEvent.KEYCODE_DPAD_LEFT))
        saver.maybeStart(isPlaying = false) { titles }
        assertFalse(saver.active)
    }
}
