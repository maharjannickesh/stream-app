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

private const val CACHE_FILE = "provider_catalog.json"

/** Everything the provider carries, movies then series, cached on disk. */
@OptIn(ExperimentalSerializationApi::class)
class ProviderCatalog(
    private val client: XtreamClient,
    cacheDir: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val file = File(cacheDir, CACHE_FILE)
    private val ageFile = File(cacheDir, "$CACHE_FILE.fetchedAt")
    private val lock = Mutex()
    // Separate from [lock], so a refresh that takes minutes does not hold up [entries].
    private val refreshLock = Mutex()
    // A catalog made before a clear belongs to the old account and must not write again.
    private val generation = synchronized(diskLock) { clears }

    /** The cached catalog however old it is; fetches only when there is no readable cache. */
    suspend fun entries(): List<ProviderEntry> = lock.withLock {
        withContext(Dispatchers.IO) { readCached()?.entries ?: fetch() }
    }

    /** How long ago the cache was fetched, or null when there is no cache file. */
    suspend fun ageMs(): Long? = withContext(Dispatchers.IO) {
        fetchedAt()?.let { now() - it }
    }

    /** The catalog's fetch time, the stamp a snapshot is tied to; null when there is no catalog file. */
    suspend fun stamp(): Long? = withContext(Dispatchers.IO) { fetchedAt() }

    private fun fetchedAt(): Long? {
        if (!file.exists()) return null
        // From the sidecar: decoding the whole catalog for one number would cost too much memory.
        val recorded = try {
            ageFile.readText().toLongOrNull()
        } catch (_: IOException) {
            null
        }
        // A cache written before the sidecar existed is dated by the file itself.
        return recorded ?: file.lastModified()
    }

    /** Fetches whatever the cache's age. A failure is thrown and leaves the cache as it was. */
    suspend fun refresh(): List<ProviderEntry> = refreshLock.withLock {
        withContext(Dispatchers.IO) { fetch() }
    }

    /** An empty answer is more likely a provider fault than a catalog, so it is not cached. */
    private suspend fun fetch(): List<ProviderEntry> =
        (client.vodStreams() + client.seriesList()).also { if (it.isNotEmpty()) write(it) }

    /** Null when there is no cache or it cannot be read. */
    private fun readCached(): Cached? =
        try {
            file.inputStream().buffered().use { Json.decodeFromStream<Cached>(it) }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) { // includes SerializationException
            null
        }

    /** Failing to cache is not failing to load, so a write error is dropped. */
    private fun write(entries: List<ProviderEntry>) {
        synchronized(diskLock) {
            if (generation != clears) return
            val fetchedAt = now()
            val written = replace(file) { temp ->
                temp.outputStream().buffered().use {
                    Json.encodeToStream(Cached(fetchedAt, entries), it)
                }
            }
            if (written) replace(ageFile) { it.writeText(fetchedAt.toString()) }
        }
    }

    /** Renamed into place so a reader or a killed process never sees half a file. */
    private fun replace(target: File, writeTo: (File) -> Unit): Boolean {
        val temp = File(target.path + ".tmp")
        val replaced = try {
            writeTo(temp)
            temp.renameTo(target)
        } catch (_: IOException) {
            false
        }
        if (!replaced) temp.delete()
        return replaced
    }

    @Serializable
    private data class Cached(val fetchedAt: Long, val entries: List<ProviderEntry>)

    companion object {
        /** A cache older than this is stale: still served, but due a [refresh]. */
        const val MAX_AGE_MS = 24 * 60 * 60 * 1000L

        // Shared by every instance: the one clearing is not the one still fetching.
        private val diskLock = Any()
        private var clears = 0

        /**
         * Deletes the cache, for when the account changes. Catalogs made before this still fetch
         * but no longer write.
         */
        fun clear(cacheDir: File) = synchronized(diskLock) {
            clears++
            // The prefix also covers CatalogIndex's snapshot, provider_catalog.json.index.
            cacheDir.listFiles().orEmpty()
                .filter { it.name.startsWith(CACHE_FILE) }
                .forEach { it.delete() }
        }
    }
}
