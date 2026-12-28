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
) {
    val isConfigured: Boolean
        get() = xtreamHost.isNotBlank() && xtreamUser.isNotBlank() &&
            xtreamPass.isNotBlank() && tmdbKey.isNotBlank()
}
