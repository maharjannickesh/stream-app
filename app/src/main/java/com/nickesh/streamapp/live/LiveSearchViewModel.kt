package com.nickesh.streamapp.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.data.Scope
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LiveSearchState(
    val query: String = "",
    val scope: Scope = Scope.REGIONS,
    val channels: List<Channel> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
)

/**
 * Channels whose name holds the typed text, out of [index] for the chosen scope. An index is asked
 * for only when first needed and kept from then on; the filtering is done in memory.
 */
class LiveSearchViewModel(
    private val index: suspend (Scope) -> List<Channel>,
    private val debounceMs: Long = 180L,
    // All countries is tens of thousands of names, too many to go through on the main thread.
    private val compute: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val _state = MutableStateFlow(LiveSearchState())
    val state: StateFlow<LiveSearchState> = _state.asStateFlow()

    // Loaded and loading indexes; a failed one is dropped, so that it is asked for again. They run
    // apart from the search, so that typing does not restart a load.
    private val indexes = mutableMapOf<Scope, Deferred<List<Channel>?>>()
    private var job: Job? = null

    fun onQuery(q: String) {
        val current = _state.value
        // The same search, though the text may differ by a space.
        if (q.trim() == current.query.trim()) {
            _state.update { it.copy(query = q) }
            return
        }
        if (q.isBlank()) {
            job?.cancel()
            _state.update { it.copy(query = q, channels = emptyList(), loading = false, failed = false) }
            // A load under way still has its indicator to show.
            if (indexes[current.scope]?.isCompleted == false) search()
        } else {
            _state.update { it.copy(query = q) }
            search(debounceMs)
        }
    }

    fun setScope(scope: Scope) {
        if (scope == _state.value.scope) return
        // The other scope's matches are not this one's.
        _state.update { it.copy(scope = scope, channels = emptyList()) }
        search()
    }

    fun retry() {
        if (_state.value.failed) search()
    }

    private fun search(wait: Long = 0) {
        job?.cancel()
        val scope = _state.value.scope
        val query = _state.value.query.trim()
        // Loading from the first keystroke, so the wait does not read as "no matches".
        _state.update {
            it.copy(loading = query.isNotEmpty() || indexes[scope]?.isCompleted != true, failed = false)
        }
        job = viewModelScope.launch {
            delay(wait)
            val channels = indexFor(scope).await()
            if (channels == null) {
                _state.update { it.copy(channels = emptyList(), loading = false, failed = true) }
                return@launch
            }
            val found = if (query.isEmpty()) {
                emptyList()
            } else {
                withContext(compute) { channels.filter { it.name.contains(query, ignoreCase = true) } }
            }
            // A newer search may have taken over while this one could not be interrupted.
            ensureActive()
            _state.update { it.copy(channels = found, loading = false) }
        }
    }

    private fun indexFor(scope: Scope): Deferred<List<Channel>?> =
        indexes[scope] ?: viewModelScope.async(start = CoroutineStart.LAZY) {
            try {
                index(scope)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The class only: provider messages and URLs can carry the password.
                Logger.getLogger(LiveSearchViewModel::class.java.name)
                    .warning("Channel index failed: ${e::class.simpleName}")
                indexes.remove(scope)
                null
            }
        }.also { indexes[scope] = it }
}
