package com.nickesh.streamapp.data

import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream

private const val MAX_AGE_MS = 24 * 60 * 60 * 1000L
private const val CATEGORIES_FILE = "live_categories.json"
private const val CHANNELS_PREFIX = "live_ch_"

/**
 * The live categories and, one category at a time, their channels, each cached on disk for a day.
 * Nothing is kept in memory, since all the channels together run to tens of thousands. No provider
 * address, password or stream URL is written.
 */
@OptIn(ExperimentalSerializationApi::class)
class LiveCatalog(
    private val client: XtreamClient,
    private val cacheDir: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    // One lock per file, so different categories can load at the same time.
    private val locks = ConcurrentHashMap<String, Mutex>()
    // A catalog made before a clear belongs to the old account and must not write again.
    private val generation = synchronized(diskLock) { clears }

    suspend fun categories(): List<LiveCategory> =
        cached(CATEGORIES_FILE, LiveCategory.serializer()) { client.liveCategories() }

    /** As the provider lists them: separator rows included and region blank. */
    suspend fun channels(categoryId: String): List<Channel> {
        // The id is the provider's, so it must not be able to name a path.
        val name = CHANNELS_PREFIX + categoryId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json"
        return cached(name, Channel.serializer()) {
            client.liveStreams(categoryId).map(::withoutSecrets)
        }
    }

    /** A logo is usually on a third-party host, but one that is not must not be written down. */
    private fun withoutSecrets(channel: Channel): Channel =
        if (channel.logoUrl?.let(client::isSecretUrl) == true) channel.copy(logoUrl = null)
        else channel

    private suspend fun <T> cached(
        name: String,
        item: KSerializer<T>,
        fetch: suspend () -> List<T>,
    ): List<T> = locks.getOrPut(name) { Mutex() }.withLock {
        withContext(Dispatchers.IO) {
            val file = File(cacheDir, name)
            val serializer = Cached.serializer(item)
            read(file, serializer) ?: fetch().also { write(file, serializer, it) }
        }
    }

    /** Null when there is no cache, it cannot be read, or it has expired. */
    private fun <T> read(file: File, serializer: KSerializer<Cached<T>>): List<T>? {
        val cached = try {
            file.inputStream().buffered().use { Json.decodeFromStream(serializer, it) }
        } catch (_: IOException) {
            return null
        } catch (_: IllegalArgumentException) { // includes SerializationException
            return null
        }
        return cached.items.takeIf { now() - cached.fetchedAt in 0..MAX_AGE_MS }
    }

    /** Failing to cache is not failing to load, so a write error is dropped. */
    private fun <T> write(file: File, serializer: KSerializer<Cached<T>>, items: List<T>) {
        val temp = File(file.path + ".tmp")
        synchronized(diskLock) {
            if (generation != clears) return
            try {
                temp.outputStream().buffered().use {
                    Json.encodeToStream(serializer, Cached(now(), items), it)
                }
                // Renamed into place so a killed process never leaves half a cache.
                if (!temp.renameTo(file)) temp.delete()
            } catch (_: IOException) {
                temp.delete()
            }
        }
    }

    @Serializable
    private data class Cached<T>(val fetchedAt: Long, val items: List<T>)

    companion object {
        // Shared by every instance: the one clearing is not the one still fetching.
        private val diskLock = Any()
        private var clears = 0

        /**
         * Deletes everything cached here, for when the account changes. Catalogs made before this
         * still fetch but no longer write.
         */
        fun clear(cacheDir: File) = synchronized(diskLock) {
            clears++
            cacheDir.listFiles().orEmpty()
                .filter {
                    it.name.startsWith(CATEGORIES_FILE) || it.name.startsWith(CHANNELS_PREFIX)
                }
                .forEach { it.delete() }
        }
    }
}
