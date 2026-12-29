package com.nickesh.streamapp.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.data.ContentSection
import com.nickesh.streamapp.data.NowPlaying
import com.nickesh.streamapp.data.Region
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// Long enough that running along a rail asks the provider nothing.
private const val ENRICH_DEBOUNCE_MS = 300L

/** What the Live TV landing shows. */
data class LiveHome(val sections: List<ContentSection>, val countries: List<Region>)

sealed interface LiveLoad {
    data object Loading : LiveLoad
    data class Ready(val home: LiveHome) : LiveLoad
    data object Failed : LiveLoad
}

/**
 * The Live TV landing: what [load] found, which channel the hero is showing, and what is on it. The
 * guide and artwork are asked for the focused channel only.
 */
class LiveViewModel(
    private val load: suspend () -> LiveHome,
    private val reduceMotion: () -> Boolean = { false },
    private val nowPlayingOf: suspend (Channel) -> NowPlaying? = { null },
    private val backdropOf: suspend (String) -> String? = { null },
) : ViewModel() {
    private val _state = MutableStateFlow<LiveLoad>(LiveLoad.Loading)
    val state: StateFlow<LiveLoad> = _state.asStateFlow()

    private val _focused = MutableStateFlow<Channel?>(null)
    val focused: StateFlow<Channel?> = _focused.asStateFlow()

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    private val _heroBackdrop = MutableStateFlow<String?>(null)
    val heroBackdrop: StateFlow<String?> = _heroBackdrop.asStateFlow()

    private var enrichment: Job? = null

    val motionReduced: Boolean get() = reduceMotion()

    init {
        fetch()
    }

    fun onFocus(ch: Channel?) {
        enrichment?.cancel()
        // At once, so one channel's programme never shows under another's name.
        _nowPlaying.value = null
        _heroBackdrop.value = null
        _focused.value = ch
        if (ch != null) enrichment = enrich(ch)
    }

    fun retry() {
        if (_state.value == LiveLoad.Loading) return
        _state.value = LiveLoad.Loading
        onFocus(null)
        fetch()
    }

    private fun enrich(ch: Channel): Job = viewModelScope.launch {
        try {
            delay(ENRICH_DEBOUNCE_MS)
            val playing = nowPlayingOf(ch)
            // A newer focus may have taken over while this one could not be interrupted.
            ensureActive()
            _nowPlaying.value = playing
            if (playing == null) return@launch
            val backdrop = backdropOf(playing.title)
            ensureActive()
            _heroBackdrop.value = backdrop
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The class only, as for a load.
            Logger.getLogger(LiveViewModel::class.java.name)
                .warning("Enrichment failed: ${e::class.simpleName}")
        }
    }

    private fun fetch() {
        viewModelScope.launch {
            val home = try {
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The class only: provider messages and URLs can carry the password.
                Logger.getLogger(LiveViewModel::class.java.name)
                    .warning("Load failed: ${e::class.simpleName}")
                null
            }
            _state.value = if (home == null || (home.sections.isEmpty() && home.countries.isEmpty())) {
                LiveLoad.Failed
            } else {
                LiveLoad.Ready(home)
            }
        }
    }
}
