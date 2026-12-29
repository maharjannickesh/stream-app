package com.nickesh.streamapp.refresh

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.nickesh.streamapp.services.RefreshToast
import com.nickesh.streamapp.ui.theme.Tokens
import kotlinx.coroutines.flow.Flow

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
 * Shows each result from [outcomes] in a [NoticePill]. [onOutcome] hears every outcome.
 */
@Composable
fun RefreshDonePill(
    outcomes: Flow<ManualOutcome>,
    reduceMotion: () -> Boolean,
    onOutcome: (ManualOutcome) -> Unit,
    modifier: Modifier = Modifier,
) {
    NoticePill(outcomes, reduceMotion, modifier) { outcome ->
        onOutcome(outcome)
        donePillFor(outcome)?.let {
            Notice(
                RefreshToast(it.text, Tokens.Text),
                ring = it.ring,
                millis = if (outcome == ManualOutcome.Failed) FAILED_PILL_MS else NOTICE_PILL_MS,
            )
        }
    }
}
