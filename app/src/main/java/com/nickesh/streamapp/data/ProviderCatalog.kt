package com.nickesh.streamapp.data

import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream

private const val MAX_AGE_MS = 24 * 60 * 60 * 1000L
private const val CACHE_FILE = "provider_catalog.json"

/** Everything the provider carries, movies then series, cached on disk for a day. */
@OptIn(ExperimentalSerializationApi::class)
class ProviderCatalog(
    private val client: XtreamClient,
    cacheDir: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val file = File(cacheDir, CACHE_FILE)
    private val lock = Mutex()
    // A catalog made before a clear belongs to the old account and must not write again.
    private val generation = synchronized(diskLock) { clears }

    suspend fun entries(): List<ProviderEntry> = lock.withLock {
        withContext(Dispatchers.IO) { read() ?: fetch() }
    }

    /** Fetches whatever the cache's age. A failure is thrown and leaves the cache as it was. */
    suspend fun refresh(): List<ProviderEntry> = lock.withLock {
        withContext(Dispatchers.IO) { fetch() }
    }

    private suspend fun fetch(): List<ProviderEntry> =
        (client.vodStreams() + client.seriesList()).also(::write)

    /** Null when there is no cache, it cannot be read, or it has expired. */
    private fun read(): List<ProviderEntry>? {
        val cached = try {
            file.inputStream().buffered().use { Json.decodeFromStream<Cached>(it) }
        } catch (_: IOException) {
            return null
        } catch (_: IllegalArgumentException) { // includes SerializationException
            return null
        }
        return cached.entries.takeIf { now() - cached.fetchedAt in 0..MAX_AGE_MS }
    }

    /** Failing to cache is not failing to load, so a write error is dropped. */
    private fun write(entries: List<ProviderEntry>) {
        val temp = File(file.path + ".tmp")
        synchronized(diskLock) {
            if (generation != clears) return
            try {
                temp.outputStream().buffered().use {
                    Json.encodeToStream(Cached(now(), entries), it)
                }
                // Renamed into place so a killed process never leaves half a cache.
                if (!temp.renameTo(file)) temp.delete()
            } catch (_: IOException) {
                temp.delete()
            }
        }
    }

    @Serializable
    private data class Cached(val fetchedAt: Long, val entries: List<ProviderEntry>)

    companion object {
        // Shared by every instance: the one clearing is not the one still fetching.
        private val diskLock = Any()
        private var clears = 0

        /**
         * Deletes the cache, for when the account changes. Catalogs made before this still fetch
         * but no longer write.
         */
        fun clear(cacheDir: File) = synchronized(diskLock) {
            clears++
            cacheDir.listFiles().orEmpty()
                .filter { it.name.startsWith(CACHE_FILE) }
                .forEach { it.delete() }
        }
    }
}
