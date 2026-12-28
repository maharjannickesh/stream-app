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

/** Everything the provider carries, movies then series, cached on disk for a day. */
@OptIn(ExperimentalSerializationApi::class)
class ProviderCatalog(
    private val client: XtreamClient,
    cacheDir: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val file = File(cacheDir, "provider_catalog.json")
    private val lock = Mutex()

    suspend fun entries(): List<ProviderEntry> = lock.withLock {
        withContext(Dispatchers.IO) {
            read() ?: (client.vodStreams() + client.seriesList()).also(::write)
        }
    }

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
        try {
            temp.outputStream().buffered().use { Json.encodeToStream(Cached(now(), entries), it) }
            // Renamed into place so a killed process never leaves half a cache.
            if (!temp.renameTo(file)) temp.delete()
        } catch (_: IOException) {
            temp.delete()
        }
    }

    @Serializable
    private data class Cached(val fetchedAt: Long, val entries: List<ProviderEntry>)
}
