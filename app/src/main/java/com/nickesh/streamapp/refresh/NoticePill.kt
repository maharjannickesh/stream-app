package com.nickesh.streamapp.refresh

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.nickesh.streamapp.services.RefreshToast
import com.nickesh.streamapp.services.RefreshToastView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

internal const val NOTICE_PILL_MS = 3000L

/** One showing of the corner pill: what it says, its border, and how long it stays. */
internal data class Notice(
    val toast: RefreshToast,
    val ring: Color,
    val millis: Long = NOTICE_PILL_MS,
)

/**
 * Shows what [noticeFor] makes of each of [events] for a while, then goes; it takes no focus. It
 * fades, or under [reduceMotion] appears and goes at once. A null notice takes the pill down.
 */
@Composable
internal fun <T> NoticePill(
    events: Flow<T>,
    reduceMotion: () -> Boolean,
    modifier: Modifier = Modifier,
    noticeFor: (T) -> Notice?,
) {
    // Kept after it is hidden, so there is still something to fade out.
    var notice by remember { mutableStateOf<Notice?>(null) }
    var visible by remember { mutableStateOf(false) }
    var still by remember { mutableStateOf(false) }
    LaunchedEffect(events) {
        // A newer event cuts short the one on show.
        events.collectLatest { event ->
            val next = noticeFor(event)
            still = reduceMotion()
            if (next == null) {
                visible = false
                return@collectLatest
            }
            notice = next
            visible = true
            delay(next.millis)
            visible = false
        }
    }
    AnimatedVisibility(
        visible,
        modifier,
        enter = if (still) EnterTransition.None else fadeIn(),
        exit = if (still) ExitTransition.None else fadeOut(),
    ) {
        notice?.let { RefreshToastView(it.toast, ring = it.ring) }
    }
}
