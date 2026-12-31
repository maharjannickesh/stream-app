package com.nickesh.streamapp.nav

import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.ResumeItem
import com.nickesh.streamapp.home.MenuItem
import com.nickesh.streamapp.player.PlaybackExtras
import com.nickesh.streamapp.player.PlayerSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface Screen {
    object Home : Screen
    data class Title(val title: PlayableTitle) : Screen
    object Settings : Screen
    /** Shown in place of everything until the app is configured. */
    object Setup : Screen
    /** The base of the Movies and Series sections. */
    data class Category(val kind: Kind) : Screen
    data class Genre(val kind: Kind, val genreId: Int, val name: String) : Screen
    /** The base of the Live TV section. */
    object Live : Screen
    /** The continents there are regions in, as a grid. */
    object LiveCountries : Screen
    /** One continent's regions; [continent] is the name of a Continent. */
    data class LiveContinent(val continent: String) : Screen
    data class LiveCountry(val region: String) : Screen
    /** All of one kind of live content, such as sports. */
    data class LiveSection(val type: String) : Screen
    /** [resume] is what progress is saved under; null saves none. A [live] stream has no seeking. */
    data class Player(
        val url: String,
        val label: String,
        val resume: ResumeItem?,
        val live: Boolean = false,
        /** Set for a player opened by a link, so that each is a new one; 0 otherwise. */
        val request: Int = 0,
        /** The copies of what is playing, to switch between; empty when there is no choice. */
        val sources: List<PlayerSource> = emptyList(),
        /**
         * Finds the copies, and what comes next, once the player is up, when [sources] was not
         * known beforehand.
         */
        val extrasLoader: (suspend () -> PlaybackExtras)? = null,
    ) : Screen {
        // Each press makes a new loader, which must not make it a different player to push.
        override fun equals(other: Any?) = other is Player && other.url == url &&
            other.label == label && other.resume == resume && other.live == live &&
            other.request == request && other.sources == sources

        override fun hashCode() = listOf(url, label, resume, live, request, sources).hashCode()

        // The url carries the provider password.
        override fun toString() = "Player(label=$label)"
    }
}

/** The section a screen belongs to; null for the screens that do not draw one as active. */
fun sectionOf(screen: Screen): MenuItem? = when (screen) {
    Screen.Home -> MenuItem.HOME
    is Screen.Category -> screen.kind.section
    is Screen.Genre -> screen.kind.section
    Screen.Live, Screen.LiveCountries, is Screen.LiveContinent, is Screen.LiveCountry,
    is Screen.LiveSection,
    -> MenuItem.LIVE_TV
    is Screen.Title, is Screen.Player, Screen.Settings, Screen.Setup -> null
}

private val Kind.section: MenuItem
    get() = when (this) {
        Kind.MOVIE -> MenuItem.MOVIES
        Kind.SERIES -> MenuItem.SERIES
    }

/** The screens on top of each other, a section at the bottom. Only the last one is shown. */
class Navigator {
    private val _stack = MutableStateFlow<List<Screen>>(listOf(Screen.Home))
    val stack: StateFlow<List<Screen>> = _stack.asStateFlow()
    private var linkRequests = 0

    /** Pushing what is already on top does nothing, so a double press cannot stack it twice. */
    fun push(s: Screen) {
        if (_stack.value.last() != s) _stack.value = _stack.value + s
    }

    /** Jumps to a section, dropping whatever was stacked: there is no Back between sections. */
    fun selectSection(item: MenuItem) {
        val base = when (item) {
            MenuItem.HOME -> Screen.Home
            MenuItem.MOVIES -> Screen.Category(Kind.MOVIE)
            MenuItem.SERIES -> Screen.Category(Kind.SERIES)
            MenuItem.LIVE_TV -> Screen.Live
            // Settings is not a section: it stacks, so Back returns to where it was opened from.
            MenuItem.SETTINGS -> return push(Screen.Settings)
        }
        _stack.value = listOf(base)
    }

    /**
     * Plays over Home what a link from outside the app asked for. It is a new player even if the same
     * title is already up: that one was paused when the app was left.
     */
    fun playFromLink(
        url: String,
        label: String,
        resume: ResumeItem?,
        sources: List<PlayerSource> = emptyList(),
        extrasLoader: (suspend () -> PlaybackExtras)? = null,
    ) {
        selectSection(MenuItem.HOME)
        push(
            Screen.Player(
                url,
                label,
                resume,
                request = ++linkRequests,
                sources = sources,
                extrasLoader = extrasLoader,
            ),
        )
    }

    /** Replaces the top screen with [screen], keeping the rest of the stack. */
    fun replaceTop(screen: Screen) {
        _stack.value = _stack.value.dropLast(1) + screen
    }

    fun openGenre(kind: Kind, id: Int, name: String) = push(Screen.Genre(kind, id, name))

    fun openCountries() = push(Screen.LiveCountries)

    fun openContinent(name: String) = push(Screen.LiveContinent(name))

    fun openCountry(region: String) = push(Screen.LiveCountry(region))

    fun openSection(type: String) = push(Screen.LiveSection(type))

    /** False when only the section is left, which is never removed. */
    fun pop(): Boolean {
        if (_stack.value.size == 1) return false
        _stack.value = _stack.value.dropLast(1)
        return true
    }
}
