package com.nickesh.streamapp.data

import java.io.File
import java.io.IOException
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream

private const val MAX_RECENTS = 15

/**
 * A live channel kept on disk. Holds no stream URL or password: the play URL is rebuilt from
 * [streamId] at tap time.
 */
@Serializable
data class SavedChannel(
    val streamId: Int,
    val name: String,
    val logoUrl: String?,
    val epgChannelId: String?,
    val region: String,
    val categoryId: String,
)

/** The channels marked as favorites, in the order they were added. Reads and writes block. */
class FavoritesStore(cacheDir: File) {
    private val file = ChannelFile(File(cacheDir, "favorites.json"))

    /** Adds [ch], or removes the entry with its streamId if there is one. */
    @Synchronized
    fun toggle(ch: SavedChannel) {
        val saved = file.read()
        val others = saved.filterNot { it.streamId == ch.streamId }
        file.write(if (others.size < saved.size) others else saved + ch)
    }

    @Synchronized
    fun all(): List<SavedChannel> = file.read()

    @Synchronized
    fun has(streamId: Int): Boolean = file.read().any { it.streamId == streamId }

    /** Forgets everything, for when the account changes: its stream ids mean nothing to another. */
    @Synchronized
    fun clear() = file.delete()
}

/** The channels watched lately, most recent first. Reads and writes block. */
class RecentsStore(cacheDir: File) {
    private val file = ChannelFile(File(cacheDir, "recents.json"))

    @Synchronized
    fun record(ch: SavedChannel) {
        val others = file.read().filterNot { it.streamId == ch.streamId }
        file.write((listOf(ch) + others).take(MAX_RECENTS))
    }

    @Synchronized
    fun all(): List<SavedChannel> = file.read()

    /** As [FavoritesStore.clear]. */
    @Synchronized
    fun clear() = file.delete()
}

/** A list of channels in one JSON file. Callers synchronize. */
@OptIn(ExperimentalSerializationApi::class)
private class ChannelFile(private val file: File) {
    private val temp = File(file.path + ".tmp")

    fun delete() {
        temp.delete()
        file.delete()
    }

    fun read(): List<SavedChannel> = try {
        file.inputStream().buffered().use { Json.decodeFromStream<List<SavedChannel>>(it) }
    } catch (_: IOException) {
        emptyList()
    } catch (_: IllegalArgumentException) { // includes SerializationException
        emptyList()
    }

    fun write(channels: List<SavedChannel>) {
        try {
            temp.outputStream().buffered().use { Json.encodeToStream(channels, it) }
            // Renamed into place so a killed process never leaves half a file.
            if (!temp.renameTo(file)) temp.delete()
        } catch (_: IOException) {
            temp.delete()
        }
    }
}
