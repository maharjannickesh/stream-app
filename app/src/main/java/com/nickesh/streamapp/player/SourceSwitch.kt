package com.nickesh.streamapp.player

/** With one copy or none there is nothing to choose. */
internal fun shouldShowSourcesButton(sources: List<PlayerSource>): Boolean = sources.size > 1

/** The row of the source playing, or -1 if it is not listed. */
internal fun currentSourceIndex(sources: List<PlayerSource>, currentUrl: String): Int =
    sources.indexOfFirst { it.url == currentUrl }

/** Picking what is already playing must not reload it. */
internal fun isSwitch(currentUrl: String, picked: PlayerSource): Boolean = picked.url != currentUrl
