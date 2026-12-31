package com.nickesh.streamapp.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The watchlist as the screens see it. Changes show at once and are written behind. Call from the
 * main thread; [io] must run one thing at a time, so that writes land in the order they were made.
 */
class WatchlistState(
    private val store: WatchlistStore,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
) {
    var saved by mutableStateOf<List<TitleSummary>>(emptyList())
        private set

    private var edits = 0

    init {
        sync {}
    }

    fun isSaved(kind: Kind, tmdbId: Int): Boolean = saved.any { it.kind == kind && it.tmdbId == tmdbId }

    fun isSaved(summary: TitleSummary): Boolean = isSaved(summary.kind, summary.tmdbId)

    /** As [WatchlistStore.toggle]. */
    fun toggle(summary: TitleSummary) {
        saved = if (isSaved(summary)) {
            saved.filterNot { it.kind == summary.kind && it.tmdbId == summary.tmdbId }
        } else {
            listOf(summary) + saved
        }
        sync { store.toggle(summary) }
    }

    fun clear() {
        saved = emptyList()
        sync { store.clear() }
    }

    /** Runs [write], then takes what is on disk, unless a later change is still on its way there. */
    private fun sync(write: () -> Unit) {
        val edit = ++edits
        scope.launch {
            val onDisk = withContext(io) {
                write()
                store.all()
            }
            if (edit == edits) saved = onDisk
        }
    }
}
