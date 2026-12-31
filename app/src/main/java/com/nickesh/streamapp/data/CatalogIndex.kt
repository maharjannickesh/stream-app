package com.nickesh.streamapp.data

import java.io.File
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
 *
 * With a [snapshotFile], what is built is also saved there, tied to [stamp] (which catalog) and
 * [appVersion], and a later first use loads it without reading the catalog at all.
 */
class CatalogIndex(
    private val entries: suspend () -> List<ProviderEntry>,
    private val snapshotFile: File? = null,
    private val stamp: suspend () -> Long? = { null },
    private val appVersion: Int = 0,
) {
    // For `CatalogIndex { ... }`: a trailing lambda would otherwise go to the last parameter.
    constructor(entries: suspend () -> List<ProviderEntry>) : this(entries, snapshotFile = null)

    private val lock = Mutex()
    @Volatile
    private var cached: CatalogMatcher? = null

    suspend fun matcher(): CatalogMatcher {
        // Without the lock, so a kept matcher is not held up while a snapshot is being written.
        cached?.let { return it }
        return lock.withLock { cached ?: (loadSnapshot() ?: buildAndSave()).also { cached = it } }
    }

    /** A best-effort hint, read without the lock: only for UI feedback. */
    fun isReady(): Boolean = cached != null

    /**
     * Indexes [entries] and replaces the kept matcher; until then readers get the old one.
     * Callers must not run this concurrently; the one caller, RefreshViewModel, is single-flight.
     */
    suspend fun rebuild(entries: List<ProviderEntry>) {
        // Built outside the lock: it takes seconds, and readers must not wait on it.
        val fresh = index(entries)
        val fetchedAt = if (snapshotFile != null) stamp() else null
        lock.withLock {
            cached = fresh
            // Under the lock, like the save in [matcher]: two writes would share a temp file.
            saveSnapshot(fresh, fetchedAt)
        }
    }

    private suspend fun loadSnapshot(): CatalogMatcher? {
        val file = snapshotFile ?: return null
        val fetchedAt = stamp() ?: return null
        return withContext(Dispatchers.IO) { CatalogSnapshot.read(file, fetchedAt, appVersion) }
    }

    private suspend fun buildAndSave(): CatalogMatcher {
        val before = if (snapshotFile != null) stamp() else null
        val matcher = index(entries())
        // Kept before the slow save: readers need not wait for it, and a cancel cannot lose it.
        cached = matcher
        if (snapshotFile != null) {
            // Stamped after [entries], which may have just fetched the catalog. A stamp that moved
            // from one catalog to another means these entries may be the old one's.
            val after = stamp()
            if (before == null || before == after) saveSnapshot(matcher, after)
        }
        return matcher
    }

    /** Does nothing without a file or a stamp; a failed write only costs the next launch a build. */
    private suspend fun saveSnapshot(matcher: CatalogMatcher, fetchedAt: Long?) {
        val file = snapshotFile ?: return
        if (fetchedAt == null) return
        withContext(Dispatchers.IO) { CatalogSnapshot.write(file, matcher, fetchedAt, appVersion) }
    }

    // Indexing tens of thousands of entries is too slow for the caller's thread.
    private suspend fun index(entries: List<ProviderEntry>): CatalogMatcher =
        withContext(Dispatchers.Default) { CatalogMatcher(entries) }
}
