package com.nickesh.streamapp.nav

import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.home.MenuItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface Screen {
    object Home : Screen
    data class Title(val title: PlayableTitle) : Screen
    data class Placeholder(val item: MenuItem) : Screen
    data class Player(val url: String, val label: String) : Screen {
        // The url carries the provider password.
        override fun toString() = "Player(label=$label)"
    }
}

/** The screens on top of each other, Home at the bottom. Only the last one is shown. */
class Navigator {
    private val _stack = MutableStateFlow<List<Screen>>(listOf(Screen.Home))
    val stack: StateFlow<List<Screen>> = _stack.asStateFlow()

    /** Pushing what is already on top does nothing, so a double press cannot stack it twice. */
    fun push(s: Screen) {
        if (_stack.value.last() != s) _stack.value = _stack.value + s
    }

    /** False when only Home is left, which is never removed. */
    fun pop(): Boolean {
        if (_stack.value.size == 1) return false
        _stack.value = _stack.value.dropLast(1)
        return true
    }
}
