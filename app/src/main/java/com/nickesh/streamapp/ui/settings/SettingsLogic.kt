package com.nickesh.streamapp.ui.settings

import com.nickesh.streamapp.config.AppConfig
import java.util.Locale

private val Languages = listOf("en", "es", "fr", "de", "it", "pt", "nl", "ar", "hi", "ne", "ja", "ko", "zh")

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

/** Whether the provider or TMDB clients built from [old] are out of date under [new]. */
internal fun needsRebuild(old: AppConfig, new: AppConfig): Boolean =
    accountChanged(old, new) || old.tmdbKey != new.tmdbKey

/** Whether what was cached from the provider under [old] no longer applies. */
internal fun accountChanged(old: AppConfig, new: AppConfig): Boolean =
    old.xtreamHost != new.xtreamHost || old.xtreamUser != new.xtreamUser ||
        old.xtreamPass != new.xtreamPass

/** A secret as dots; a long key keeps its ends so it can be told from another. */
internal fun mask(value: String, showEnds: Boolean): String = when {
    value.isEmpty() -> ""
    showEnds && value.length >= 16 -> value.take(4) + "•".repeat(12) + value.takeLast(4)
    // A fixed count, so the length is not given away.
    else -> "•".repeat(10)
}

internal fun nextLanguage(code: String): String =
    Languages[(Languages.indexOf(code) + 1) % Languages.size]

internal fun languageName(code: String): String =
    Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).ifEmpty { code }
