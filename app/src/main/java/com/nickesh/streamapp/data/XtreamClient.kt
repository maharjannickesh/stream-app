package com.nickesh.streamapp.data

import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.decodeToSequence
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** A movie or series the provider carries. [id] is the provider's, not TMDB's. */
@Serializable
data class ProviderEntry(
    val id: Int,
    val kind: Kind,
    val rawName: String,
    val tmdbId: Int?,
    val year: String?,
    val container: String?,
    val quality: String?,
    val language: String?,
)

data class ProviderEpisode(
    val id: Int,
    val season: Int,
    val number: Int,
    val title: String,
    val container: String,
)

internal const val DEFAULT_CONTAINER = "mp4"

/** The provider refused the username or password. */
class XtreamAuthException(message: String) : IOException(message)

/**
 * Xtream Codes API. The password is part of every request and stream URL, so no exception thrown
 * here carries a URL, a response body or a parser message (which quotes the body).
 */
@OptIn(ExperimentalSerializationApi::class)
class XtreamClient(
    private val http: OkHttpClient,
    host: String,
    private val user: String,
    private val pass: String,
) {
    private val host = host.trimEnd('/')

    suspend fun vodStreams(): List<ProviderEntry> = entries("get_vod_streams", "stream_id", Kind.MOVIE)

    suspend fun seriesList(): List<ProviderEntry> = entries("get_series", "series_id", Kind.SERIES)

    suspend fun seriesEpisodes(seriesId: Int): Map<Int, List<ProviderEpisode>> =
        request("get_series_info", "series_id" to seriesId.toString()) { body ->
            // A series with nothing in it sends "episodes": [] or omits the key.
            val seasons = Json.decodeFromStream<JsonObject>(body)["episodes"] as? JsonObject
            seasons.orEmpty().mapNotNull { (key, rows) ->
                val season = key.toIntOrNull() ?: return@mapNotNull null
                val episodes = (rows as? JsonArray).orEmpty()
                    .mapNotNull { (it as? JsonObject)?.toEpisode(season) }
                    // Rows are keyed by id on screen, where a repeat would crash.
                    .distinctBy { it.id }
                    .sortedBy { it.number }
                if (episodes.isEmpty()) null else season to episodes
            }.toMap()
        }

    suspend fun liveCategories(): List<LiveCategory> =
        request("get_live_categories", parse = ::parseLiveCategories)

    /** Every live channel, or one category's. Separator rows are included. */
    suspend fun liveStreams(categoryId: String? = null): List<Channel> {
        val query = listOfNotNull(categoryId?.let { "category_id" to it })
        return request("get_live_streams", *query.toTypedArray(), parse = ::parseLiveStreams)
    }

    /** A channel's guide from the current programme on. Empty for a channel without one. */
    suspend fun shortEpg(streamId: Int, limit: Int = 4): List<EpgEntry> =
        request("get_short_epg", "stream_id" to streamId.toString(), "limit" to limit.toString()) { body ->
            val rows = Json.decodeFromStream<JsonObject>(body)["epg_listings"] as? JsonArray
            rows.orEmpty().mapNotNull { (it as? JsonObject)?.toEpgEntry() }
        }

    fun liveUrl(streamId: Int, ext: String = "ts"): String = streamUrl("live", streamId, ext)

    /** Whether writing [url] down would give away the provider's address or a password. */
    internal fun isSecretUrl(url: String): Boolean {
        val hostName = host.toHttpUrlOrNull()?.host ?: host.substringAfter("://")
        return (hostName.isNotEmpty() && url.contains(hostName, ignoreCase = true)) ||
            (pass.isNotEmpty() && (pass in url || encodeSegment(pass) in url)) ||
            "/live/" in url
    }

    fun movieUrl(entry: ProviderEntry): String =
        streamUrl("movie", entry.id, entry.container ?: DEFAULT_CONTAINER)

    fun episodeUrl(ep: ProviderEpisode): String = streamUrl("series", ep.id, ep.container)

    /** The stream URL of a saved [ResumeItem], which keeps only these parts of it. */
    fun resumeUrl(kind: ResumeKind, streamId: Int, container: String): String {
        val type = when (kind) {
            ResumeKind.MOVIE -> "movie"
            ResumeKind.EPISODE -> "series"
        }
        return streamUrl(type, streamId, container)
    }

    // Built by hand: HttpUrl would drop an explicit default port from the host.
    private fun streamUrl(type: String, id: Int, container: String) =
        "$host/$type/${encodeSegment(user)}/${encodeSegment(pass)}/$id.$container"

    private fun encodeSegment(value: String): String =
        "http://localhost".toHttpUrl().newBuilder().addPathSegment(value).build()
            .encodedPathSegments.single()

    /** Lists run to tens of thousands of rows, so they are decoded one row at a time. */
    private suspend fun entries(action: String, idKey: String, kind: Kind): List<ProviderEntry> =
        request(action) { body ->
            Json.decodeToSequence<JsonObject>(body, DecodeSequenceMode.ARRAY_WRAPPED)
                .mapNotNull { it.toEntry(idKey, kind) }
                .toList()
        }

    private fun parseLiveCategories(body: InputStream): List<LiveCategory> =
        Json.decodeToSequence<JsonObject>(body, DecodeSequenceMode.ARRAY_WRAPPED)
            .mapNotNull { it.toLiveCategory() }
            .toList()

    private fun parseLiveStreams(body: InputStream): List<Channel> =
        Json.decodeToSequence<JsonObject>(body, DecodeSequenceMode.ARRAY_WRAPPED)
            .mapNotNull { it.toChannel() }
            .toList()

    private suspend fun <T> request(
        action: String,
        vararg query: Pair<String, String>,
        parse: (InputStream) -> T,
    ): T = withContext(Dispatchers.IO) {
        val url = "$host/player_api.php".toHttpUrl().newBuilder().apply {
            addQueryParameter("username", user)
            addQueryParameter("password", pass)
            addQueryParameter("action", action)
            query.forEach { (name, value) -> addQueryParameter(name, value) }
        }.build()
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) {
                val message = "Xtream $action failed: HTTP ${response.code}"
                throw if (response.code == 401 || response.code == 403) XtreamAuthException(message)
                else IOException(message)
            }
            try {
                parse(response.body!!.byteStream())
            } catch (_: SerializationException) {
                // No cause attached: see the class comment.
                throw IOException("Xtream $action failed: unexpected response")
            }
        }
    }

    private fun JsonObject.text(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.number(key: String): Int? = text(key)?.toIntOrNull()

    private fun JsonObject.toEntry(idKey: String, kind: Kind): ProviderEntry? {
        val id = number(idKey) ?: return null
        val name = text("name") ?: return null
        val released = text("year") ?: text("releaseDate") ?: text("release_date")
        return ProviderEntry(
            id = id,
            kind = kind,
            rawName = name,
            tmdbId = (number("tmdb") ?: number("tmdb_id"))?.takeIf { it > 0 },
            year = released?.take(4)?.takeIf { it.length == 4 && it.toIntOrNull() != null }
                ?: NameTags.year(name),
            container = text("container_extension"),
            quality = NameTags.quality(name),
            language = NameTags.language(name),
        )
    }

    private fun JsonObject.toLiveCategory(): LiveCategory? {
        val id = text("category_id") ?: return null
        val name = text("category_name") ?: return null
        return LiveCategory(id, name)
    }

    private fun JsonObject.toChannel(): Channel? {
        val id = number("stream_id") ?: return null
        val name = text("name") ?: return null
        return Channel(
            streamId = id,
            name = name,
            logoUrl = text("stream_icon"),
            epgChannelId = text("epg_channel_id"),
            categoryId = text("category_id").orEmpty(),
            region = "",
            tvArchive = number("tv_archive") == 1,
        )
    }

    private fun JsonObject.toEpgEntry(): EpgEntry? {
        val title = text("title") ?: return null
        return EpgEntry(
            title = Epg.decode(title),
            desc = text("description")?.let(Epg::decode),
            startTs = text("start_timestamp")?.toLongOrNull() ?: 0,
            stopTs = text("stop_timestamp")?.toLongOrNull() ?: 0,
            nowPlaying = number("now_playing") == 1,
        )
    }

    private fun JsonObject.toEpisode(season: Int): ProviderEpisode? {
        val id = number("id") ?: return null
        val number = number("episode_num") ?: return null
        return ProviderEpisode(
            id = id,
            season = season,
            number = number,
            title = text("title") ?: "Episode $number",
            container = text("container_extension") ?: DEFAULT_CONTAINER,
        )
    }
}
