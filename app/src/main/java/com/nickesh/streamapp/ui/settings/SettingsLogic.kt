package com.nickesh.streamapp.ui.settings

import com.nickesh.streamapp.config.AppConfig
import com.nickesh.streamapp.data.DEFAULT_LIVE_REGIONS
import com.nickesh.streamapp.refresh.RefreshState
import java.util.Locale

internal val Languages = listOf("en", "es", "fr", "de", "it", "pt", "nl", "ar", "hi", "ne", "ja", "ko", "zh")

/** What is saved: no stray spaces, and a server address the clients can use. */
internal fun AppConfig.normalized(): AppConfig {
    val host = xtreamHost.trim().trimEnd('/')
    return copy(
        xtreamHost = if (host.isEmpty() || "://" in host) host else "http://$host",
        xtreamUser = xtreamUser.trim(),
        xtreamPass = xtreamPass.trim(),
        tmdbKey = tmdbKey.trim(),
        wyzieKey = wyzieKey.trim(),
    )
}

// What was stored may predate [normalized], so both sides go through it: a save that only tidies
// a value is not a change.

/** Whether the provider or TMDB clients built from [old] are out of date under [new]. */
internal fun needsRebuild(old: AppConfig, new: AppConfig): Boolean =
    accountChanged(old, new) || old.normalized().tmdbKey != new.normalized().tmdbKey

/** Whether what was cached from the provider under [old] no longer applies. */
internal fun accountChanged(old: AppConfig, new: AppConfig): Boolean {
    val before = old.normalized()
    val after = new.normalized()
    return before.xtreamHost != after.xtreamHost || before.xtreamUser != after.xtreamUser ||
        before.xtreamPass != after.xtreamPass
}

/** Whether [new] is another server than [old]'s. Having had no server does not count. */
internal fun serverChanged(old: AppConfig, new: AppConfig): Boolean {
    val before = old.normalized().xtreamHost
    return before.isNotEmpty() && before != new.normalized().xtreamHost
}

/**
 * Whether favorites and recents saved under [old] no longer apply. Stream ids are the server's own, so
 * another user or password on it keeps them.
 */
internal fun shouldClearLiveSaves(old: AppConfig, new: AppConfig): Boolean = serverChanged(old, new)

/**
 * [current] with [code] turned on (added at the end) or off. An empty result is allowed: nothing
 * chosen means [DEFAULT_LIVE_REGIONS].
 */
internal fun liveRegionsAfterToggle(current: List<String>, code: String): List<String> =
    if (code in current) current - code else current + code

/** Tells one set of regions in effect from another, to key what was loaded for them. */
internal fun regionsSignature(config: AppConfig): String =
    config.liveRegions.ifEmpty { DEFAULT_LIVE_REGIONS }.joinToString(",")

/** What the form saves: its [draft], and the regions of [saved], which are not edited in it. */
internal fun draftToSave(draft: AppConfig, saved: AppConfig): AppConfig =
    draft.normalized().copy(liveRegions = saved.liveRegions)

/** A secret as dots; a long key keeps its ends so it can be told from another. */
internal fun mask(value: String, showEnds: Boolean): String = when {
    value.isEmpty() -> ""
    showEnds && value.length >= 16 -> value.take(4) + "•".repeat(12) + value.takeLast(4)
    // A fixed count, so the length is not given away.
    else -> "•".repeat(10)
}

internal fun nextLanguage(code: String): String =
    Languages[(Languages.indexOf(code) + 1) % Languages.size]

private val QualityCaps = listOf(null, "1080p", "720p", "SD")

internal fun nextQuality(cap: String?): String? =
    QualityCaps[(QualityCaps.indexOf(cap) + 1) % QualityCaps.size]

internal fun qualityLabel(cap: String?): String = cap.takeIf { it in QualityCaps } ?: "Highest"

internal fun languageName(code: String): String =
    Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).ifEmpty { code }

/** The Library button's label, which shows that a run is under way. */
internal fun updateLibraryLabel(state: RefreshState): String =
    if (state == RefreshState.Refreshing) "Refreshing…" else "Update library"
