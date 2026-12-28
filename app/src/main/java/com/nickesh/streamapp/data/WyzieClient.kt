package com.nickesh.streamapp.data

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** A subtitle file that can be downloaded from [url] without a key. */
data class Subtitle(val url: String, val display: String, val language: String, val format: String)

/**
 * Wyzie Subs search. The key is part of the request URL, so nothing here logs, and no failure is
 * passed on to the caller.
 */
class WyzieClient(
    private val http: OkHttpClient,
    private val baseUrl: String = "https://sub.wyzie.io/",
) {
    /**
     * Subtitles for the TMDB title, or for one episode when [season] and [episode] are both given.
     * Empty when there are none or the search fails.
     */
    suspend fun search(
        tmdbId: Int,
        season: Int? = null,
        episode: Int? = null,
        key: String,
        language: String? = null,
    ): List<Subtitle> = withContext(Dispatchers.IO) {
        try {
            val url = baseUrl.toHttpUrl().newBuilder().apply {
                addPathSegment("search")
                addQueryParameter("id", tmdbId.toString())
                if (season != null && episode != null) {
                    addQueryParameter("season", season.toString())
                    addQueryParameter("episode", episode.toString())
                }
                if (!language.isNullOrBlank()) addQueryParameter("language", language)
                addQueryParameter("format", "srt,vtt")
                addQueryParameter("to", "vtt")
                addQueryParameter("key", key)
            }.build()
            http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (response.isSuccessful) parse(response.body!!.string()) else emptyList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parse(body: String): List<Subtitle> =
        (Json.parseToJsonElement(body) as? JsonArray).orEmpty().mapNotNull { row ->
            val fields = row as? JsonObject ?: return@mapNotNull null
            fun text(name: String) =
                (fields[name] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            // The player would open a file: or content: address too.
            val url = text("url")?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                ?: return@mapNotNull null
            val language = text("language").orEmpty()
            val display = text("display") ?: language.ifEmpty { return@mapNotNull null }
            Subtitle(url, display, language, text("format").orEmpty())
        }
}
