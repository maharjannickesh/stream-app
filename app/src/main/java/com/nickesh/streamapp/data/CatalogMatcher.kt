package com.nickesh.streamapp.data

/** A TMDB title the provider carries. [sources] is never empty, best quality first. */
data class PlayableTitle(val summary: TitleSummary, val sources: List<ProviderEntry>)

private val QUALITY_ORDER = listOf("4K", "1080p", "720p", "SD")

/**
 * Finds the provider's copies of a TMDB title. A tmdbId match wins outright. Only entries the
 * provider gave no tmdbId are matched by name, and with the prefix kept if the cleaned name finds nothing,
 * since cleaning can take a leading title word ("It - ...") for a language prefix.
 */
class CatalogMatcher(entries: List<ProviderEntry>) {
    private val byId: Map<Pair<Kind, Int?>, List<ProviderEntry>>
    private val byTitle: Map<Pair<Kind, String>, List<ProviderEntry>>
    private val byRawName: Map<Pair<Kind, String>, List<ProviderEntry>>

    init {
        val (identified, unidentified) = entries.partition { it.tmdbId != null }
        byId = identified.groupBy { it.kind to it.tmdbId }
        byTitle = unidentified.groupBy { it.kind to normalize(NameTags.cleanTitle(it.rawName)) }
        byRawName = unidentified.groupBy { it.kind to normalize(NameTags.titleKeepingPrefix(it.rawName)) }
    }

    fun match(t: TitleSummary): List<ProviderEntry> {
        val matches = byId[t.kind to t.tmdbId] ?: matchByName(t)
        return matches.sortedBy { entry ->
            QUALITY_ORDER.indexOf(entry.quality).takeIf { it >= 0 } ?: QUALITY_ORDER.size
        }
    }

    private fun matchByName(t: TitleSummary): List<ProviderEntry> {
        val name = normalize(t.title)
        // A name of only punctuation normalizes to nothing and would match every other such name.
        if (name.isEmpty()) return emptyList()
        val key = t.kind to name
        fun Map<Pair<Kind, String>, List<ProviderEntry>>.sameYear() =
            this[key].orEmpty().filter { it.year == null || t.year == null || it.year == t.year }
        return byTitle.sameYear().ifEmpty { byRawName.sameYear() }
    }

    private fun normalize(name: String) = name.lowercase().filter { it.isLetterOrDigit() }
}
