package com.nickesh.streamapp.data

import java.io.File
import java.io.IOException
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream

private const val BROWSE_MAX_AGE_MS = 24 * 60 * 60 * 1000L

/**
 * The last Movies and Series sections that were built, cached on disk for a day so they can be shown
 * at once. Holds titles and provider ids only, never a stream URL or a password: the only addresses
 * kept are TMDB images, written as their path. Reads and writes block.
 */
@OptIn(ExperimentalSerializationApi::class)
class BrowseCache(
    private val cacheDir: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    // A cache made before a clear belongs to the old account and must not write again.
    private val generation = synchronized(diskLock) { clears }

    /** Null when there is no cache, it cannot be read, or it has expired. */
    fun read(kind: Kind): CategoryHome? {
        val cached = try {
            file(kind).inputStream().buffered().use { Json.decodeFromStream<Cached>(it) }
        } catch (_: IOException) {
            return null
        } catch (_: IllegalArgumentException) { // includes SerializationException
            return null
        }
        return cached.home.takeIf { now() - cached.builtAt in 0..BROWSE_MAX_AGE_MS }
            ?.mapImages(::expandImage)
    }

    /** Failing to cache is not failing to load, so a write error is dropped. */
    fun write(kind: Kind, home: CategoryHome) {
        val file = file(kind)
        val temp = File(file.path + ".tmp")
        synchronized(diskLock) {
            if (generation != clears) return
            try {
                val cached = Cached(now(), home.mapImages(::shortenImage))
                temp.outputStream().buffered().use { Json.encodeToStream(cached, it) }
                // Renamed into place so a killed process never leaves half a cache.
                if (!temp.renameTo(file)) temp.delete()
            } catch (_: IOException) {
                temp.delete()
            }
        }
    }

    private fun file(kind: Kind) = File(cacheDir, fileName(kind))

    private fun CategoryHome.mapImages(transform: (String?) -> String?): CategoryHome {
        fun PlayableTitle.mapped() = copy(
            summary = summary.copy(
                posterUrl = transform(summary.posterUrl),
                backdropUrl = transform(summary.backdropUrl),
            ),
        )
        return CategoryHome(
            hero.map { it.mapped() },
            rails.map { rail -> rail.copy(titles = rail.titles.map { it.mapped() }) },
        )
    }

    @Serializable
    private data class Cached(val builtAt: Long, val home: CategoryHome)

    companion object {
        // Shared by every instance: the one clearing is not the one still writing.
        private val diskLock = Any()
        private var clears = 0

        private fun fileName(kind: Kind) = "browse_${kind.name.lowercase()}.json"

        /**
         * Deletes both sections' caches, for when the account changes. Caches made before this
         * still read but no longer write.
         */
        fun clear(cacheDir: File) = synchronized(diskLock) {
            clears++
            val names = Kind.entries.map(::fileName)
            cacheDir.listFiles().orEmpty()
                .filter { file -> names.any { file.name.startsWith(it) } }
                .forEach { it.delete() }
        }
    }
}
