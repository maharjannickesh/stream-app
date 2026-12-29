package com.nickesh.streamapp.data

import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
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
// When the channels were last invalidated. Under the prefix, so that a clear removes it too.
private const val INVALIDATED_FILE = "live_ch_invalidated"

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

    /** How often invalidated channels were given because fetching them failed. */
    @Volatile
    var fallbacks = 0
        private set

    suspend fun categories(): List<LiveCategory> =
        cached(CATEGORIES_FILE, LiveCategory.serializer()) { client.liveCategories() }

    /** As the provider lists them: separator rows included and region blank. */
    suspend fun channels(categoryId: String): List<Channel> =
        cached(channelsFile(categoryId), Channel.serializer(), ::invalidatedAt) {
            fetchChannels(categoryId)
        }

    /** The moment to invalidate as of: taken before a fetch, what that fetch writes stays fresh. */
    fun invalidationMark(): Long = now()

    /**
     * Makes [channels] ask the provider again for every category cached before [since], the next
     * time each is read. What is cached is kept, and given if that fails or finds nothing.
     */
    suspend fun invalidateChannels(since: Long = invalidationMark()) = withContext(Dispatchers.IO) {
        synchronized(diskLock) {
            if (generation == clears) {
                File(cacheDir, INVALIDATED_FILE).writeText(since.toString())
                invalidations++
            }
        }
    }

    /** [categories], fetched whatever the cache's age. A failure is thrown and changes nothing. */
    suspend fun refreshCategories(): List<LiveCategory> =
        refreshed(CATEGORIES_FILE, LiveCategory.serializer()) { client.liveCategories() }

    /** [channels], fetched whatever the cache's age. A failure is thrown and changes nothing. */
    suspend fun refreshChannels(categoryId: String): List<Channel> =
        refreshed(channelsFile(categoryId), Channel.serializer()) { fetchChannels(categoryId) }

    /** Whether the categories can be had without asking the provider. */
    suspend fun hasCache(): Boolean = withContext(Dispatchers.IO) {
        read(File(cacheDir, CATEGORIES_FILE), Cached.serializer(LiveCategory.serializer())) != null
    }

    // The id is the provider's, so it must not be able to name a path.
    private fun channelsFile(categoryId: String): String =
        CHANNELS_PREFIX + categoryId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json"

    private suspend fun fetchChannels(categoryId: String): List<Channel> =
        client.liveStreams(categoryId).map(::withoutSecrets)

    /** A logo is usually on a third-party host, but one that is not must not be written down. */
    private fun withoutSecrets(channel: Channel): Channel =
        if (channel.logoUrl?.let(client::isSecretUrl) == true) channel.copy(logoUrl = null)
        else channel

    private suspend fun <T> cached(
        name: String,
        item: KSerializer<T>,
        invalidatedAt: () -> Long = { Long.MIN_VALUE },
        fetch: suspend () -> List<T>,
    ): List<T> = locked(name, item) { file, serializer ->
        val cached = read(file, serializer)
        if (cached != null && cached.fetchedAt >= invalidatedAt()) return@locked cached.items
        try {
            keepOrWrite(file, serializer, cached, fetch())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Only an invalidated list is left to fall back on; an expired one is not read.
            if (cached == null) throw e
            // The class only: provider messages and URLs can carry the password.
            Logger.getLogger(LiveCatalog::class.java.name)
                .warning("Live fetch failed: ${e::class.simpleName}")
            fallbacks++
            cached.items
        }
    }

    private fun invalidatedAt(): Long =
        try {
            File(cacheDir, INVALIDATED_FILE).readText().toLongOrNull() ?: Long.MIN_VALUE
        } catch (_: IOException) {
            Long.MIN_VALUE
        }

    /** An empty answer does not replace a cached list: what is cached is given instead. */
    private suspend fun <T> refreshed(
        name: String,
        item: KSerializer<T>,
        fetch: suspend () -> List<T>,
    ): List<T> = locked(name, item) { file, serializer ->
        val fresh = fetch()
        keepOrWrite(file, serializer, read(file, serializer), fresh)
    }

    /** Writes [fresh] and gives it, unless it is empty and [cached] is not. */
    private fun <T> keepOrWrite(
        file: File,
        serializer: KSerializer<Cached<T>>,
        cached: Cached<T>?,
        fresh: List<T>,
    ): List<T> =
        if (fresh.isEmpty() && !cached?.items.isNullOrEmpty()) {
            cached!!.items
        } else {
            fresh.also { write(file, serializer, it) }
        }

    private suspend fun <T> locked(
        name: String,
        item: KSerializer<T>,
        block: suspend (File, KSerializer<Cached<T>>) -> List<T>,
    ): List<T> = locks.getOrPut(name) { Mutex() }.withLock {
        withContext(Dispatchers.IO) { block(File(cacheDir, name), Cached.serializer(item)) }
    }

    /** Null when there is no cache, it cannot be read, or it has expired. */
    private fun <T> read(file: File, serializer: KSerializer<Cached<T>>): Cached<T>? {
        val cached = try {
            file.inputStream().buffered().use { Json.decodeFromStream(serializer, it) }
        } catch (_: IOException) {
            return null
        } catch (_: IllegalArgumentException) { // includes SerializationException
            return null
        }
        return cached.takeIf { now() - it.fetchedAt in 0..MAX_AGE_MS }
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

        /** How often channels have been invalidated, for whoever holds some in memory. */
        @Volatile
        var invalidations = 0
            private set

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
