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
import com.nickesh.streamapp.ui.theme.Tokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

private const val DONE_PILL_MS = 3000L
private const val FAILED_PILL_MS = 4000L

/** What the corner pill says once a refresh the user asked for has ended. */
data class DonePill(val text: String, val ring: Color)

/** Null for a start: the chip and the button's label already say so. */
fun donePillFor(outcome: ManualOutcome): DonePill? = when (outcome) {
    ManualOutcome.Started -> null
    ManualOutcome.Done -> DonePill("Library updated", Tokens.Success)
    ManualOutcome.Failed ->
        DonePill("Couldn't update — still using your saved library", Tokens.Danger)
}

/**
 * Shows each result from [outcomes] for a few seconds, then goes; it takes no focus. It fades,
 * or under [reduceMotion] appears and goes at once. [onOutcome] hears every outcome.
 */
@Composable
fun RefreshDonePill(
    outcomes: Flow<ManualOutcome>,
    reduceMotion: () -> Boolean,
    onOutcome: (ManualOutcome) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Kept after it is hidden, so there is still something to fade out.
    var pill by remember { mutableStateOf<DonePill?>(null) }
    var visible by remember { mutableStateOf(false) }
    var still by remember { mutableStateOf(false) }
    LaunchedEffect(outcomes) {
        // A newer outcome cuts short the one on show.
        outcomes.collectLatest { outcome ->
            onOutcome(outcome)
            still = reduceMotion()
            val next = donePillFor(outcome)
            if (next == null) {
                visible = false
                return@collectLatest
            }
            pill = next
            visible = true
            delay(if (outcome == ManualOutcome.Failed) FAILED_PILL_MS else DONE_PILL_MS)
            visible = false
        }
    }
    AnimatedVisibility(
        visible,
        modifier,
        enter = if (still) EnterTransition.None else fadeIn(),
        exit = if (still) ExitTransition.None else fadeOut(),
    ) {
        pill?.let { RefreshToastView(RefreshToast(it.text, Tokens.Text), ring = it.ring) }
    }
}
