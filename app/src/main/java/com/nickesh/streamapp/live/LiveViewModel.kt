package com.nickesh.streamapp.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.data.ContentSection
import com.nickesh.streamapp.data.Region
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the Live TV landing shows. */
data class LiveHome(val sections: List<ContentSection>, val countries: List<Region>)

sealed interface LiveLoad {
    data object Loading : LiveLoad
    data class Ready(val home: LiveHome) : LiveLoad
    data class Failed(val message: String? = null) : LiveLoad
}

/** The Live TV landing: what [load] found, and which channel the hero is showing. */
class LiveViewModel(
    private val load: suspend () -> LiveHome,
    private val reduceMotion: () -> Boolean = { false },
) : ViewModel() {
    private val _state = MutableStateFlow<LiveLoad>(LiveLoad.Loading)
    val state: StateFlow<LiveLoad> = _state.asStateFlow()

    private val _focused = MutableStateFlow<Channel?>(null)
    val focused: StateFlow<Channel?> = _focused.asStateFlow()

    val motionReduced: Boolean get() = reduceMotion()

    init {
        fetch()
    }

    fun onFocus(ch: Channel?) {
        _focused.value = ch
    }

    fun retry() {
        if (_state.value == LiveLoad.Loading) return
        _state.value = LiveLoad.Loading
        _focused.value = null
        fetch()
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
                LiveLoad.Failed()
            } else {
                LiveLoad.Ready(home)
            }
        }
    }
}
