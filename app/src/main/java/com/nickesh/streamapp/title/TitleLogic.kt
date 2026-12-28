package com.nickesh.streamapp.title

import com.nickesh.streamapp.data.EpisodeMeta
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.ProviderEntry
import com.nickesh.streamapp.data.ProviderEpisode
import com.nickesh.streamapp.data.TitleDetails
import java.util.Locale

/** A playable episode, with TMDB's description of it when there is one. */
data class EpisodeItem(val provider: ProviderEpisode, val meta: EpisodeMeta?)

object TitleLogic {
    /** [meta] must be for the same season. The provider decides which episodes exist. */
    fun mergeEpisodes(provider: List<ProviderEpisode>, meta: List<EpisodeMeta>): List<EpisodeItem> {
        val byNumber = meta.associateBy { it.number }
        return provider.map { EpisodeItem(it, byNumber[it.number]) }
    }

    /** "2024 · 2h 08m · Action · ★ 7.6 · 4K · EN", leaving out whatever is unknown. */
    fun factsLine(d: TitleDetails, best: ProviderEntry?): String {
        // A series is measured in seasons: TMDB's runtime for one is that of an episode.
        val length = if (d.summary.kind == Kind.SERIES) {
            d.seasonCount?.takeIf { it > 0 }?.let { if (it == 1) "1 season" else "$it seasons" }
        } else {
            runtimeText(d.runtimeMin)
        }
        return listOfNotNull(
            d.summary.year,
            length,
            d.summary.genres.firstOrNull(),
            d.summary.rating?.let { String.format(Locale.US, "★ %.1f", it) },
            best?.quality,
            best?.language,
        ).joinToString(" · ")
    }

    /** The lowest-numbered season; season 0 holds specials, so it only counts when alone. */
    fun firstSeason(seasons: Collection<Int>): Int = seasons.filter { it > 0 }.minOrNull() ?: seasons.min()

    fun runtimeText(min: Int?): String? = when {
        min == null || min <= 0 -> null
        min < 60 -> "${min}m"
        else -> String.format(Locale.US, "%dh %02dm", min / 60, min % 60)
    }
}
