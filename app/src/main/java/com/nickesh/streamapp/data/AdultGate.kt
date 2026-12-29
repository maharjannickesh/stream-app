package com.nickesh.streamapp.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Held in memory only, so that every new process starts out hidden. */
object AdultGate {
    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked.asStateFlow()

    fun reveal() {
        _unlocked.value = true
    }

    fun hide() {
        _unlocked.value = false
    }

    fun apply(toggle: AdultToggle) = when (toggle) {
        AdultToggle.REVEAL -> reveal()
        AdultToggle.HIDE -> hide()
    }
}
