package com.nickesh.streamapp.nav

import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.ResumeItem
import com.nickesh.streamapp.home.MenuItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface Screen {
    object Home : Screen
    data class Title(val title: PlayableTitle) : Screen
    object Settings : Screen
    /** Shown in place of everything until the app is configured. */
    object Setup : Screen
    data class Placeholder(val item: MenuItem) : Screen
    /** [resume] is what progress is saved under; null saves none. */
    data class Player(val url: String, val label: String, val resume: ResumeItem?) : Screen {
        // The url carries the provider password.
        override fun toString() = "Player(label=$label)"
    }
}

/** The section a screen is the base of; null for the screens that stack on top of one. */
fun sectionOf(screen: Screen): MenuItem? = when (screen) {
    Screen.Home -> MenuItem.HOME
    is Screen.Placeholder -> screen.item
    is Screen.Title, is Screen.Player, Screen.Settings, Screen.Setup -> null
}

/** The screens on top of each other, a section at the bottom. Only the last one is shown. */
class Navigator {
    private val _stack = MutableStateFlow<List<Screen>>(listOf(Screen.Home))
    val stack: StateFlow<List<Screen>> = _stack.asStateFlow()

    /** Pushing what is already on top does nothing, so a double press cannot stack it twice. */
    fun push(s: Screen) {
        if (_stack.value.last() != s) _stack.value = _stack.value + s
    }

    /** Jumps to a section, dropping whatever was stacked: there is no Back between sections. */
    fun selectSection(item: MenuItem) {
        // Settings is not a section: it stacks, so Back returns to where it was opened from.
        if (item == MenuItem.SETTINGS) return push(Screen.Settings)
        _stack.value = listOf(if (item == MenuItem.HOME) Screen.Home else Screen.Placeholder(item))
    }

    /** False when only the section is left, which is never removed. */
    fun pop(): Boolean {
        if (_stack.value.size == 1) return false
        _stack.value = _stack.value.dropLast(1)
        return true
    }
}
