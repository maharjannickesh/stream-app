package com.nickesh.streamapp.data

import java.io.File
import java.io.IOException
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream

private const val HOME_MAX_AGE_MS = 7 * 24 * 60 * 60 * 1000L

/**
 * The last home that was built, cached on disk for a week so it can be shown at once. Holds titles
 * and provider ids only, never a stream URL or a password. Reads and writes block.
 */
@OptIn(ExperimentalSerializationApi::class)
class HomeCache(
    cacheDir: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val file = File(cacheDir, FILE_NAME)

    // A cache made before a clear belongs to the old account and must not write again.
    private val generation = synchronized(diskLock) { clears }

    /** Null when there is no cache, it cannot be read, or it has expired. */
    fun read(): HomeContent? {
        val cached = try {
            file.inputStream().buffered().use { Json.decodeFromStream<Cached>(it) }
        } catch (_: IOException) {
            return null
        } catch (_: IllegalArgumentException) { // includes SerializationException
            return null
        }
        return cached.content.takeIf { now() - cached.builtAt in 0..HOME_MAX_AGE_MS }
    }

    /** Failing to cache is not failing to load, so a write error is dropped. */
    fun write(content: HomeContent) {
        val temp = File(file.path + ".tmp")
        synchronized(diskLock) {
            if (generation != clears) return
            try {
                temp.outputStream().buffered().use { Json.encodeToStream(Cached(now(), content), it) }
                // Renamed into place so a killed process never leaves half a cache.
                if (!temp.renameTo(file)) temp.delete()
            } catch (_: IOException) {
                temp.delete()
            }
        }
    }

    @Serializable
    private data class Cached(val builtAt: Long, val content: HomeContent)

    companion object {
        private const val FILE_NAME = "home_content.json"

        // Shared by every instance: the one clearing is not the one still writing.
        private val diskLock = Any()
        private var clears = 0

        /**
         * Deletes the cached home, for when the account changes. Caches made before this still
         * read but no longer write.
         */
        fun clear(cacheDir: File) = synchronized(diskLock) {
            clears++
            cacheDir.listFiles().orEmpty()
                .filter { it.name.startsWith(FILE_NAME) }
                .forEach { it.delete() }
        }
    }
}
