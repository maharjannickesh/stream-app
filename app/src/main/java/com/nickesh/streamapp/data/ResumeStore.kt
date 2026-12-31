package com.nickesh.streamapp.data

import java.io.File
import java.io.IOException
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream

internal const val STARTED_MIN = 0.03f
internal const val DONE = 0.95f
private const val MAX = 10
// More than [MAX], so entries too barely started to show are not lost at once.
private const val KEPT = 50

private const val TMDB_IMAGES = "https://image.tmdb.org/t/p/"
private const val TMDB_MARK = "tmdb:"

/** A TMDB image address as it is written to disk. Any other address is dropped. */
internal fun shortenImage(url: String?): String? =
    url?.takeIf { it.startsWith(TMDB_IMAGES) }?.let { TMDB_MARK + it.removePrefix(TMDB_IMAGES) }

internal fun expandImage(stored: String?): String? =
    stored?.let { TMDB_IMAGES + it.removePrefix(TMDB_MARK) }

enum class ResumeKind { MOVIE, EPISODE }

@Serializable
data class ResumeItem(
    val key: String, // "movie-<tmdbId>" or "series-<tmdbId>" (one card per title; latest episode wins)
    val kind: ResumeKind,
    val tmdbId: Int,
    val title: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val subLabel: String?, // e.g. "S1 · E3" for an episode, null for a movie
    val streamId: Int, // provider stream id to rebuild the play URL at play time
    val container: String, // the stream's file extension, the other half of that URL
    val season: Int? = null,
    val episode: Int? = null,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val queued: Boolean = false, // a next episode put in Continue Watching before it has started
) {
    val progress: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/**
 * How far into each title playback got, kept on disk. Holds titles and provider ids only, never a
 * stream URL or a password: the only addresses kept are TMDB images, written as their path.
 * Reads and writes block.
 */
@OptIn(ExperimentalSerializationApi::class)
class ResumeStore(cacheDir: File) {
    private val file = File(cacheDir, "resume.json")

    /** Replaces the entry with the same key. A finished item is removed instead. */
    @Synchronized
    fun upsert(item: ResumeItem) {
        val others = read().filterNot { it.key == item.key }
        write(if (item.progress >= DONE) others else others + item)
    }

    /** The entry under [key], however far into it playback got. */
    @Synchronized
    fun find(key: String): ResumeItem? = read().find { it.key == key }

    @Synchronized
    fun remove(key: String) {
        write(read().filterNot { it.key == key })
    }

    /** Queued items, and started and unfinished ones, most recent first. */
    @Synchronized
    fun inProgress(): List<ResumeItem> = read()
        .filter { it.queued || (it.progress >= STARTED_MIN && it.progress < DONE) }
        .sortedByDescending { it.updatedAt }
        .take(MAX)

    private fun read(): List<ResumeItem> {
        val stored = try {
            file.inputStream().buffered().use { Json.decodeFromStream<List<ResumeItem>>(it) }
        } catch (_: IOException) {
            return emptyList()
        } catch (_: IllegalArgumentException) { // includes SerializationException
            return emptyList()
        }
        return stored.map {
            it.copy(posterUrl = expandImage(it.posterUrl), backdropUrl = expandImage(it.backdropUrl))
        }
    }

    private fun write(items: List<ResumeItem>) {
        val stored = items.sortedByDescending { it.updatedAt }.take(KEPT).map {
            it.copy(posterUrl = shortenImage(it.posterUrl), backdropUrl = shortenImage(it.backdropUrl))
        }
        val temp = File(file.path + ".tmp")
        try {
            temp.outputStream().buffered().use { Json.encodeToStream(stored, it) }
            // Renamed into place so a killed process never leaves half a file.
            if (!temp.renameTo(file)) temp.delete()
        } catch (_: IOException) {
            temp.delete()
        }
    }
}
