package com.nickesh.streamapp.refresh

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nickesh.streamapp.data.ProviderEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** A catalog this old on resume is refreshed before it reaches its 24 hour limit. */
const val PROACTIVE_THRESHOLD_MS = 23L * 60 * 60 * 1000

/**
 * Whether a cache of [ageMs] is due a refresh; null means there is none to refresh. A negative age
 * means the clock moved back since it was fetched, so its real age is unknown.
 */
fun shouldRefreshOnResume(ageMs: Long?, thresholdMs: Long): Boolean =
    ageMs != null && (ageMs < 0 || ageMs >= thresholdMs)

sealed interface RefreshState {
    data object Idle : RefreshState
    data object Refreshing : RefreshState
    data class Done(val at: Long) : RefreshState
    data object Failed : RefreshState
}

/** What to tell a user who asked for a refresh. */
enum class ManualOutcome { Started, Done, Failed }

/**
 * Refreshes the library in the background: the catalog, then the index built from it, then Live TV.
 * One run at a time. A Live TV failure does not fail the run.
 */
class RefreshViewModel(
    private val refreshCatalog: suspend () -> List<ProviderEntry>,
    private val rebuildIndex: suspend (List<ProviderEntry>) -> Unit,
    private val refreshLive: suspend () -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = { Log.w("RefreshViewModel", it) },
) : ViewModel() {
    private val _state = MutableStateFlow<RefreshState>(RefreshState.Idle)
    val state: StateFlow<RefreshState> = _state.asStateFlow()

    // Buffered so a collector busy reloading does not hold the run in Refreshing.
    private val _refreshed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Sent once for each run that replaced the library. */
    val refreshed: SharedFlow<Unit> = _refreshed.asSharedFlow()

    /**
     * How many runs have replaced the library. A screen that was away when [refreshed] was sent
     * compares this with what it last loaded.
     */
    var generation = 0
        private set

    private val _manualOutcome = MutableSharedFlow<ManualOutcome>(extraBufferCapacity = 4)

    /** Sent only for runs the user asked for; an automatic one says nothing. */
    val manualOutcome: SharedFlow<ManualOutcome> = _manualOutcome.asSharedFlow()

    fun refresh(manual: Boolean = false) {
        if (_state.value == RefreshState.Refreshing) return
        _state.value = RefreshState.Refreshing
        if (manual) _manualOutcome.tryEmit(ManualOutcome.Started)
        viewModelScope.launch {
            try {
                val entries = refreshCatalog()
                // A provider fault: rebuilding from nothing would empty the library.
                if (entries.isEmpty()) {
                    log("Refresh failed: empty catalog")
                    _state.value = RefreshState.Failed
                    if (manual) _manualOutcome.emit(ManualOutcome.Failed)
                    return@launch
                }
                rebuildIndex(entries)
                try {
                    refreshLive()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The class only, here and below: request URLs carry the account.
                    log("Live refresh failed: ${e::class.simpleName}")
                }
                generation++
                _refreshed.emit(Unit)
                _state.value = RefreshState.Done(now())
                if (manual) _manualOutcome.emit(ManualOutcome.Done)
            } catch (e: CancellationException) {
                // Not a failure, but left as Refreshing it would block every later run.
                _state.value = RefreshState.Idle
                throw e
            } catch (e: Exception) {
                log("Refresh failed: ${e::class.simpleName}")
                _state.value = RefreshState.Failed
                if (manual) _manualOutcome.emit(ManualOutcome.Failed)
            }
        }
    }
}
