package com.nickesh.streamapp.refresh

import com.nickesh.streamapp.data.GATE_CONFIRMATION
import com.nickesh.streamapp.services.RefreshToast
import com.nickesh.streamapp.ui.theme.Tokens
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map

/** A confirmation for each change of [unlocked]; its first value is only where it started. */
internal fun gateNotices(unlocked: Flow<Boolean>): Flow<RefreshToast> =
    unlocked.drop(1).map { RefreshToast(GATE_CONFIRMATION, Tokens.Text) }
