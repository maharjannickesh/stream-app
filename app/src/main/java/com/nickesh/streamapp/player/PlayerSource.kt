package com.nickesh.streamapp.player

import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.ProviderEntry

/** One copy of a title that can be played. */
data class PlayerSource(val label: String, val url: String) {
    // The url carries the provider password.
    override fun toString() = "PlayerSource(label=$label)"
}

fun sourceLabel(entry: ProviderEntry): String =
    listOfNotNull(entry.quality, entry.language).filter { it.isNotBlank() }
        .joinToString(" ")
        .ifEmpty { entry.rawName }

fun movieSources(title: PlayableTitle, movieUrl: (ProviderEntry) -> String): List<PlayerSource> =
    title.sources.map { PlayerSource(sourceLabel(it), movieUrl(it)) }
