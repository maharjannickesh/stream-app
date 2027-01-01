package com.nickesh.streamapp.services

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nickesh.streamapp.data.AdultFilter
import com.nickesh.streamapp.data.AdultGate
import com.nickesh.streamapp.data.GATE_CONFIRMATION
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.RecentSearchStore
import com.nickesh.streamapp.home.key
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// A query the provider barely carries would otherwise page through all of TMDB.
private const val MAX_EMPTY_PAGES = 10

data class SearchState(
    val query: String = "",
    val results: List<PlayableTitle> = emptyList(),
    val loading: Boolean = false,
    val atEnd: Boolean = false,
    val failed: Boolean = false,
)

/** What the provider carries among TMDB's matches for the typed text, a page at a time. */
class SearchViewModel(
    private val kind: Kind,
    private val search: suspend (Kind, String, Int) -> Pair<List<PlayableTitle>, Boolean>,
    private val debounceMs: Long = 300L,
    private val recents: RecentSearchStore? = null,
) : ViewModel() {
    private val _state = MutableStateFlow(SearchState())
    val state: StateFlow<SearchState> = _state.asStateFlow()

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 1)
    /** Words for the screen to show once, in passing. */
    val notices: SharedFlow<String> = _notices.asSharedFlow()

    private val _recent = MutableStateFlow(recents?.recent(kind).orEmpty())
    /** Earlier searches of this kind, most recent first. */
    val recent: StateFlow<List<String>> = _recent.asStateFlow()

    private var nextPage = 1
    private var job: Job? = null

    fun onQuery(text: String) {
        AdultFilter.matchPhrase(text)?.let { toggle ->
            job?.cancel()
            nextPage = 1
            _state.value = SearchState()
            AdultGate.apply(toggle)
            _notices.tryEmit(GATE_CONFIRMATION)
            return
        }
        // The same search, though the text may differ by a space.
        if (text.trim() == _state.value.query.trim()) {
            _state.update { it.copy(query = text) }
            return
        }
        job?.cancel()
        nextPage = 1
        // Loading from the first keystroke, so the wait does not read as "no results".
        _state.value = SearchState(query = text, loading = text.isNotBlank())
        if (text.isNotBlank()) fetch(debounceMs)
    }

    /**
     * Remembers the current search, if it found anything. Not a single letter, and nothing while
     * adult titles are showing.
     */
    fun commit() {
        if (AdultGate.unlocked.value) return
        val current = _state.value
        if (current.query.trim().length < 2 || current.results.isEmpty()) return
        changeRecents { add(kind, current.query) }
    }

    fun removeRecent(q: String) = changeRecents { remove(kind, q) }

    fun clearRecents() = changeRecents { clear(kind) }

    private fun changeRecents(change: RecentSearchStore.() -> Unit) {
        val store = recents ?: return
        store.change()
        _recent.value = store.recent(kind)
    }

    /** Appends the next titles. */
    fun loadMore() {
        val current = _state.value
        if (current.query.isBlank() || current.loading || current.atEnd || current.failed) return
        _state.value = current.copy(loading = true)
        fetch()
    }

    fun retry() {
        if (!_state.value.failed) return
        _state.update { it.copy(failed = false) }
        loadMore()
    }

    private fun fetch(wait: Long = 0) {
        val query = _state.value.query.trim()
        job = viewModelScope.launch {
            try {
                delay(wait)
                append(query)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                // The class only: request URLs carry the API key and the password.
                Logger.getLogger(SearchViewModel::class.java.name)
                    .warning("Search failed: ${e::class.simpleName}")
                _state.update { it.copy(failed = true) }
            } finally {
                // A replaced search must leave the flag to the one that replaced it.
                if (isActive) _state.update { it.copy(loading = false) }
            }
        }
    }

    /**
     * A page that adds nothing is passed over, as the screen only asks again once the grid has
     * grown.
     */
    private suspend fun append(query: String) {
        repeat(MAX_EMPTY_PAGES) {
            val (titles, hasMore) = search(kind, query, nextPage)
            // A newer query may have taken over while this one could not be interrupted.
            kotlin.coroutines.coroutineContext.ensureActive()
            nextPage++
            val before = _state.value.results
            val after = (before + titles).distinctBy { it.key }
            _state.update { it.copy(results = after, atEnd = !hasMore) }
            if (after.size > before.size || !hasMore) return
        }
        _state.update { it.copy(atEnd = true) }
    }
}
