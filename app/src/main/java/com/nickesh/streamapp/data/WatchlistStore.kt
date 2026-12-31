package com.nickesh.streamapp.data

import java.io.File
import java.io.IOException
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream

/**
 * The movies and series saved to watch, most recently added first, kept on disk. Holds TMDB
 * metadata only: no provider host, login, stream URL or stream id. Reads and writes block.
 */
@OptIn(ExperimentalSerializationApi::class)
class WatchlistStore(cacheDir: File) {
    private val file = File(cacheDir, "watchlist.json")
    private val temp = File(file.path + ".tmp")

    /** Adds [summary] to the front, or removes the entry with its kind and tmdbId if there is one. */
    @Synchronized
    fun toggle(summary: TitleSummary) {
        val saved = read()
        val others = saved.filterNot { it.kind == summary.kind && it.tmdbId == summary.tmdbId }
        write(if (others.size < saved.size) others else listOf(summary) + saved)
    }

    @Synchronized
    fun has(kind: Kind, tmdbId: Int): Boolean = read().any { it.kind == kind && it.tmdbId == tmdbId }

    @Synchronized
    fun all(): List<TitleSummary> = read()

    /** As [FavoritesStore.clear]. */
    @Synchronized
    fun clear() {
        temp.delete()
        file.delete()
    }

    private fun read(): List<TitleSummary> = try {
        file.inputStream().buffered().use { Json.decodeFromStream<List<TitleSummary>>(it) }
    } catch (_: IOException) {
        emptyList()
    } catch (_: IllegalArgumentException) { // includes SerializationException
        emptyList()
    }

    private fun write(titles: List<TitleSummary>) {
        try {
            temp.outputStream().buffered().use { Json.encodeToStream(titles, it) }
            // Renamed into place so a killed process never leaves half a file.
            if (!temp.renameTo(file)) temp.delete()
        } catch (_: IOException) {
            temp.delete()
        }
    }
}
