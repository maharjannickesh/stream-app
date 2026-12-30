package com.nickesh.streamapp.screensaver

import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nickesh.streamapp.data.PlayableTitle

/** What the activity is to do with a key. */
sealed interface KeyOutcome {
    /** Hand it on as usual. */
    object Pass : KeyOutcome

    /** It only woke the screen: nothing underneath may act on it. */
    object Consume : KeyOutcome

    /** As [Consume], and the title that was showing was asked for. */
    data class Open(val title: PlayableTitle) : KeyOutcome
}

private val OPEN_KEYS = setOf(
    KeyEvent.KEYCODE_DPAD_CENTER,
    KeyEvent.KEYCODE_ENTER,
    KeyEvent.KEYCODE_NUMPAD_ENTER,
    KeyEvent.KEYCODE_BUTTON_A,
)

private val VOLUME_KEYS = setOf(
    KeyEvent.KEYCODE_VOLUME_UP,
    KeyEvent.KEYCODE_VOLUME_DOWN,
    KeyEvent.KEYCODE_VOLUME_MUTE,
)

/**
 * When the screensaver is up, what it shows, and which keys it keeps. Keys are judged before the
 * window sees them, so focus stays on the screen underneath and is there on return.
 */
class ScreensaverController(
    private val now: () -> Long,
    private val order: (List<PlayableTitle>) -> List<PlayableTitle> = { it.shuffled() },
) {
    /** What is being shown; empty when the screensaver is off. */
    var titles by mutableStateOf<List<PlayableTitle>>(emptyList())
        private set
    var index by mutableIntStateOf(0)
        private set
    val active: Boolean get() = titles.isNotEmpty()

    private var lastInteractionMs = now()

    /** The key whose press woke the screen, kept until it is let go. */
    private var swallowing: Int? = null

    fun interacted() = dismiss()

    fun dismiss() {
        lastInteractionMs = now()
        titles = emptyList()
    }

    /** [trending] is only asked for once everything else says to start. */
    fun maybeStart(isPlaying: Boolean, trending: () -> List<PlayableTitle>) {
        val at = now()
        fun due(hasTrending: Boolean) = shouldStartScreensaver(
            at, lastInteractionMs, SCREENSAVER_IDLE_MS, isPlaying, hasTrending, active,
        )
        if (!due(hasTrending = true)) return
        val shown = trending().filter { it.summary.backdropUrl != null || it.summary.posterUrl != null }
        if (!due(shown.isNotEmpty())) return
        index = 0
        titles = order(shown)
    }

    fun advance() {
        index = nextSlideIndex(index, titles.size)
    }

    fun onKey(keyCode: Int, isDown: Boolean, repeat: Int): KeyOutcome {
        lastInteractionMs = now()
        if (keyCode == swallowing) {
            // A first press means the last one's release never arrived.
            if (isDown && repeat == 0) {
                swallowing = null
            } else {
                if (!isDown) swallowing = null
                return KeyOutcome.Consume
            }
        }
        if (!active) return KeyOutcome.Pass
        if (keyCode in VOLUME_KEYS) {
            dismiss()
            return KeyOutcome.Pass
        }
        if (!isDown) return KeyOutcome.Consume
        val shown = titles[index]
        swallowing = keyCode
        dismiss()
        return if (keyCode in OPEN_KEYS) KeyOutcome.Open(shown) else KeyOutcome.Consume
    }
}
