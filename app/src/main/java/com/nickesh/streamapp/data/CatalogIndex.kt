package com.nickesh.streamapp.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The provider's catalog read and indexed once, then shared. The catalog runs to hundreds of
 * thousands of entries and tens of megabytes, so indexing it costs seconds of CPU and a large slice
 * of a TV's memory. Home and the browse sections therefore share one [CatalogMatcher] through a
 * single [CatalogIndex] rather than each build their own: two builds at once on a low-memory TV
 * thrash it into swap and take minutes. Built on first use and kept; a failure to read the catalog
 * is thrown and nothing is kept, so the next call tries again. [rebuild] replaces what is kept.
 */
class CatalogIndex(private val entries: suspend () -> List<ProviderEntry>) {
    private val lock = Mutex()
    private var cached: CatalogMatcher? = null

    suspend fun matcher(): CatalogMatcher = lock.withLock {
        cached ?: index(entries()).also { cached = it }
    }

    /**
     * Indexes [entries] and replaces the kept matcher; until then readers get the old one.
     * Callers must not run this concurrently; the one caller, RefreshViewModel, is single-flight.
     */
    suspend fun rebuild(entries: List<ProviderEntry>) {
        // Built outside the lock: it takes seconds, and readers must not wait on it.
        val fresh = index(entries)
        lock.withLock { cached = fresh }
    }

    // Indexing tens of thousands of entries is too slow for the caller's thread.
    private suspend fun index(entries: List<ProviderEntry>): CatalogMatcher =
        withContext(Dispatchers.Default) { CatalogMatcher(entries) }
}
