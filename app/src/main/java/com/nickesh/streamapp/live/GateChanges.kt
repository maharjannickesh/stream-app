package com.nickesh.streamapp.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nickesh.streamapp.data.AdultGate
import kotlinx.coroutines.launch

/** Calls [action] each time [AdultGate] opens or shuts from how it was when this was called. */
internal fun ViewModel.onGateChange(action: (unlocked: Boolean) -> Unit) {
    var seen = AdultGate.unlocked.value
    viewModelScope.launch {
        AdultGate.unlocked.collect { unlocked ->
            if (unlocked != seen) {
                seen = unlocked
                action(unlocked)
            }
        }
    }
}
