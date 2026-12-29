package com.nickesh.streamapp.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nickesh.streamapp.data.AdultFilter
import com.nickesh.streamapp.data.AdultGate
import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.data.DEFAULT_LIVE_REGIONS
import com.nickesh.streamapp.data.GATE_CONFIRMATION
import com.nickesh.streamapp.data.RegionNames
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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// More than anyone would scroll through, and few enough to lay out without a stutter.
private const val MAX_RESULTS = 200

/** [channels] are in the order shown: the chosen regions' first, then the rest by region name. */
data class LiveSearchState(
    val query: String = "",
    val scope: Scope = Scope.REGIONS,
    val channels: List<Channel> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
)

/**
 * The first [MAX_RESULTS] channels whose name holds the typed text, out of [index] for the chosen
 * scope. No finished index is kept here: each search asks again, and [index] is what keeps a
 * complete one and tries a partial one again. The search is run again when the adult gate changes.
 */
class LiveSearchViewModel(
    private val index: suspend (Scope) -> List<Channel>,
    // The chosen regions in the user's order; none chosen means the defaults.
    private val regions: () -> List<String> = { DEFAULT_LIVE_REGIONS },
    private val debounceMs: Long = 180L,
    // All countries is tens of thousands of names, too many to go through on the main thread.
    private val compute: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val _state = MutableStateFlow(LiveSearchState())
    val state: StateFlow<LiveSearchState> = _state.asStateFlow()

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 1)
    /** Words for the screen to show once, in passing. */
    val notices: SharedFlow<String> = _notices.asSharedFlow()

    // Loads under way, shared by the searches that need them. They run apart from the search, so
    // that typing does not restart one.
    private val loading = mutableMapOf<Scope, Deferred<List<Channel>?>>()
    private var job: Job? = null

    init {
        onGateChange {
            job?.cancel()
            // A load under way may answer as things were before.
            loading.clear()
            _state.update { it.copy(channels = emptyList()) }
            search()
        }
    }

    fun onQuery(q: String) {
        AdultFilter.matchPhrase(q)?.let { toggle ->
            job?.cancel()
            _state.update { LiveSearchState(scope = it.scope) }
            AdultGate.apply(toggle)
            _notices.tryEmit(GATE_CONFIRMATION)
            return
        }
        val current = _state.value
        _state.update { it.copy(query = q) }
        // The same search, though the text may differ by a space.
        if (q.trim() != current.query.trim()) search(debounceMs)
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
        // Nothing typed, so nothing to load: all countries is only fetched to be searched.
        if (query.isEmpty()) {
            _state.update { it.copy(channels = emptyList(), loading = false, failed = false) }
            return
        }
        // Loading from the first keystroke, so the wait does not read as "no matches".
        _state.update { it.copy(loading = true, failed = false) }
        job = viewModelScope.launch {
            delay(wait)
            val channels = try {
                load(scope).await()
            } catch (e: CancellationException) {
                // Either this search was replaced, or the load itself was called off.
                ensureActive()
                _state.update { it.copy(loading = false) }
                return@launch
            }
            if (channels == null) {
                _state.update { it.copy(channels = emptyList(), loading = false, failed = true) }
                return@launch
            }
            // A replaced search does not come back from this.
            val found = withContext(compute) { matches(channels, query) }
            _state.update { it.copy(channels = found, loading = false) }
        }
    }

    private fun matches(channels: List<Channel>, query: String): List<Channel> {
        val order = regions().ifEmpty { DEFAULT_LIVE_REGIONS }
        // Ordered before the cut, so a chosen region's matches are not the ones lost.
        return channels.filter { it.name.contains(query, ignoreCase = true) }
            .sortedWith(
                compareBy<Channel> {
                    order.indexOf(it.region).takeIf { at -> at >= 0 } ?: order.size
                }.thenBy { RegionNames.of(it.region) },
            )
            .take(MAX_RESULTS)
    }

    private fun load(scope: Scope): Deferred<List<Channel>?> {
        loading[scope]?.let { return it }
        val load = viewModelScope.async(start = CoroutineStart.LAZY) {
            try {
                index(scope)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The class only: provider messages and URLs can carry the password.
                Logger.getLogger(LiveSearchViewModel::class.java.name)
                    .warning("Channel index failed: ${e::class.simpleName}")
                null
            }
        }
        loading[scope] = load
        // However it ended: the next search asks again.
        load.invokeOnCompletion { loading.remove(scope, load) }
        return load
    }
}
