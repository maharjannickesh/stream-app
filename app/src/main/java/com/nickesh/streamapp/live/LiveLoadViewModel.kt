package com.nickesh.streamapp.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface Loaded<out T> {
    data object Loading : Loaded<Nothing>
    data object Failed : Loaded<Nothing>
    data class Ready<T>(val value: T) : Loaded<T>
}

/** One thing to load for a page, kept so that coming back from the player does not load it again. */
class LiveLoadViewModel<T>(private val load: suspend () -> T) : ViewModel() {
    private val _state = MutableStateFlow<Loaded<T>>(Loaded.Loading)
    val state: StateFlow<Loaded<T>> = _state.asStateFlow()

    init {
        fetch()
    }

    fun retry() {
        if (_state.value != Loaded.Failed) return
        _state.value = Loaded.Loading
        fetch()
    }

    private fun fetch() {
        viewModelScope.launch {
            _state.value = try {
                Loaded.Ready(load())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The class only: provider messages and URLs can carry the password.
                Logger.getLogger(LiveLoadViewModel::class.java.name)
                    .warning("Load failed: ${e::class.simpleName}")
                Loaded.Failed
            }
        }
    }
}
