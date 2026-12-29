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

/**
 * [found], with the stream at [url] put first if it is not among them, so that it can be seen and
 * gone back to. With nothing found there is still no choice.
 */
fun withPlaying(found: List<PlayerSource>, url: String): List<PlayerSource> =
    if (found.isEmpty() || found.any { it.url == url }) found
    else listOf(PlayerSource("Current", url)) + found
