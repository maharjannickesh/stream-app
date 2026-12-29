package com.nickesh.streamapp.player

import com.nickesh.streamapp.data.ProviderEntry
import com.nickesh.streamapp.data.ProviderEpisode

fun movieSourcesFrom(
    copies: List<ProviderEntry>,
    movieUrl: (ProviderEntry) -> String,
): List<PlayerSource> = copies.map { PlayerSource(sourceLabel(it), movieUrl(it)) }

/**
 * One source for each copy of a series that has the episode, labelled as the copy is. [copies]
 * pairs each with its episodes by season.
 */
fun episodeSourcesFrom(
    copies: List<Pair<ProviderEntry, Map<Int, List<ProviderEpisode>>>>,
    season: Int,
    episode: Int,
    episodeUrl: (ProviderEpisode) -> String,
): List<PlayerSource> = copies.mapNotNull { (copy, bySeason) ->
    bySeason[season]?.firstOrNull { it.number == episode }
        ?.let { PlayerSource(sourceLabel(copy), episodeUrl(it)) }
}
