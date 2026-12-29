package com.nickesh.streamapp.player

import com.nickesh.streamapp.data.ProviderEntry
import com.nickesh.streamapp.data.ProviderEpisode

/** One copy of a title that can be played. */
data class PlayerSource(val label: String, val url: String) {
    // The url carries the provider password.
    override fun toString() = "PlayerSource(label=$label)"
}

fun sourceLabel(entry: ProviderEntry): String =
    listOfNotNull(entry.quality, entry.language).filter { it.isNotBlank() }
        .joinToString(" ")
        .ifEmpty { entry.rawName }

/** An episode says nothing about its quality or language: its series' [ProviderEntry] does. */
fun sourceLabel(ep: ProviderEpisode): String = ep.title
