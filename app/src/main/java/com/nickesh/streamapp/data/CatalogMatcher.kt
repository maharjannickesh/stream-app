package com.nickesh.streamapp.data

import kotlinx.serialization.Serializable

/** A TMDB title the provider carries. [sources] is never empty, best quality first. */
@Serializable
data class PlayableTitle(val summary: TitleSummary, val sources: List<ProviderEntry>)

private val QUALITY_ORDER = listOf("4K", "1080p", "720p", "SD")

/** Preferred play languages, best first; anything else ranks after these. */
private val LANGUAGE_ORDER = listOf("EN", "ES", "FR")

/**
 * The copy Play starts: the best one at or below [cap], else the lowest tagged one. An untagged copy
 * (often a CAM) is never chosen because of a cap. [sources] is non-empty and best first; a null or
 * unknown [cap] means no limit.
 */
fun preferredSource(sources: List<ProviderEntry>, cap: String?): ProviderEntry {
    val capIndex = QUALITY_ORDER.indexOf(cap)
    if (capIndex < 0) return sources.first()
    // An untagged copy's index is -1, so it is never at or below the cap.
    return sources.firstOrNull { QUALITY_ORDER.indexOf(it.quality) >= capIndex }
        ?: sources.lastOrNull { it.quality != null }
        ?: sources.first()
}

/** Rank of a source's [language] for default Play: 0=EN, 1=ES, 2=FR, 3=anything else or none. */
fun languageRank(language: String?): Int {
    val code = language?.trim()?.uppercase() ?: return LANGUAGE_ORDER.size
    // Accept the 2-letter code and the common longer forms.
    val normalized = when {
        code.startsWith("EN") -> "EN"
        code.startsWith("ES") || code.startsWith("SPA") -> "ES"
        code.startsWith("FR") || code.startsWith("FRE") || code.startsWith("FRA") -> "FR"
        else -> code
    }
    val i = LANGUAGE_ORDER.indexOf(normalized)
    return if (i >= 0) i else LANGUAGE_ORDER.size
}

/**
 * The copy Play starts: the preferred language first (English, then Spanish, then French, then any
 * other), and within that language the best quality at/below [cap] (as [preferredSource] chooses).
 * [sources] is non-empty and best-quality-first.
 */
fun defaultSource(sources: List<ProviderEntry>, cap: String?): ProviderEntry {
    val bestRank = sources.minOf { languageRank(it.language) }
    val preferred = sources.filter { languageRank(it.language) == bestRank }
    return preferredSource(preferred, cap)
}

/** [sources] reordered so the preferred languages come first (English, then Spanish, then French,
 *  then any other), keeping the original order within each language. */
fun byPreferredLanguage(sources: List<ProviderEntry>): List<ProviderEntry> =
    sources.sortedBy { languageRank(it.language) }

/**
 * Finds the provider's copies of a TMDB title. A tmdbId match wins outright. Only entries the
 * provider gave no tmdbId are matched by name, and with the prefix kept if the cleaned name finds nothing,
 * since cleaning can take a leading title word ("It - ...") for a language prefix.
 */
class CatalogMatcher {
    private val byId: Map<Pair<Kind, Int?>, List<ProviderEntry>>
    private val byTitle: Map<Pair<Kind, String>, List<ProviderEntry>>
    private val byRawName: Map<Pair<Kind, String>, List<ProviderEntry>>

    constructor(entries: List<ProviderEntry>) {
        val (identified, unidentified) = entries.partition { it.tmdbId != null }
        byId = identified.groupBy { it.kind to it.tmdbId }
        val titles = HashMap<Pair<Kind, String>, MutableList<ProviderEntry>>()
        val rawNames = HashMap<Pair<Kind, String>, MutableList<ProviderEntry>>()
        for (entry in unidentified) {
            val cleaned = normalize(NameTags.cleanTitle(entry.rawName))
            titles.getOrPut(entry.kind to cleaned) { mutableListOf() }.add(entry)
            // The two names differ only when a prefix was taken off, and this is far too slow
            // to work out for every entry just to find that they agree.
            if (NameTags.language(entry.rawName) == null) continue
            val raw = normalize(NameTags.titleKeepingPrefix(entry.rawName))
            if (raw != cleaned) rawNames.getOrPut(entry.kind to raw) { mutableListOf() }.add(entry)
        }
        byTitle = titles
        byRawName = rawNames
    }

    /** Takes indexes already built, as [CatalogSnapshot] reads them back. */
    internal constructor(
        byId: Map<Pair<Kind, Int?>, List<ProviderEntry>>,
        byTitle: Map<Pair<Kind, String>, List<ProviderEntry>>,
        byRawName: Map<Pair<Kind, String>, List<ProviderEntry>>,
    ) {
        this.byId = byId
        this.byTitle = byTitle
        this.byRawName = byRawName
    }

    internal val idIndex get() = byId
    internal val titleIndex get() = byTitle
    internal val rawNameIndex get() = byRawName

    fun match(t: TitleSummary): List<ProviderEntry> {
        val matches = byId[t.kind to t.tmdbId] ?: matchByName(t)
        return matches.bestFirst()
    }

    /**
     * The copies the provider filed under [tmdbId], in [match]'s order so that a cap on how many
     * are tried keeps the same ones. There is only the id to go on, so none are matched by name.
     */
    fun copies(kind: Kind, tmdbId: Int): List<ProviderEntry> =
        byId[kind to tmdbId].orEmpty().bestFirst()

    private fun List<ProviderEntry>.bestFirst() = sortedBy { entry ->
        QUALITY_ORDER.indexOf(entry.quality).takeIf { it >= 0 } ?: QUALITY_ORDER.size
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
