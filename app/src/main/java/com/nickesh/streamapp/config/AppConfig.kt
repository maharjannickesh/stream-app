package com.nickesh.streamapp.config

import kotlinx.serialization.Serializable

/** What the user has entered. Holds secrets, so never log it. */
@Serializable
data class AppConfig(
    val xtreamHost: String = "",
    val xtreamUser: String = "",
    val xtreamPass: String = "",
    val tmdbKey: String = "",
    val wyzieKey: String = "",
    val subtitleLang: String = "en",
    /** Live TV regions to show; empty means the defaults. */
    val liveRegions: List<String> = emptyList(),
    /** The best movie copy Play may pick ("1080p", "720p" or "SD"); null is no limit. */
    val maxQuality: String? = null,
) {
    val isConfigured: Boolean
        get() = xtreamHost.isNotBlank() && xtreamUser.isNotBlank() &&
            xtreamPass.isNotBlank() && tmdbKey.isNotBlank()

    override fun toString(): String =
        "AppConfig(xtreamHost=$xtreamHost, xtreamUser=$xtreamUser, xtreamPass=${redact(xtreamPass)}, " +
            "tmdbKey=${redact(tmdbKey)}, wyzieKey=${redact(wyzieKey)}, subtitleLang=$subtitleLang, " +
            "liveRegions=$liveRegions, maxQuality=$maxQuality)"

    private fun redact(secret: String) = if (secret.isBlank()) "" else "••••"
}
