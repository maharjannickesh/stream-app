package com.nickesh.streamapp.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nickesh.streamapp.data.Channel
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val MAX_EMPTY_PAGES = 10

data class LiveGridState(
    val channels: List<Channel> = emptyList(),
    val loading: Boolean = false,
    val atEnd: Boolean = false,
    val failed: Boolean = false,
)

/** A grid of channels, a page at a time. [page] counts from 1 and says whether there are more. */
class LiveGridViewModel(
    private val page: suspend (Int) -> Pair<List<Channel>, Boolean>,
) : ViewModel() {
    private val _state = MutableStateFlow(LiveGridState())
    val state: StateFlow<LiveGridState> = _state.asStateFlow()

    private var nextPage = 1

    init {
        loadMore()
    }

    /**
     * Appends the next channels. A page that adds none is passed over, as the screen only asks
     * again once the grid has grown.
     */
    fun loadMore() {
        val current = _state.value
        if (current.loading || current.atEnd || current.failed) return
        _state.value = current.copy(loading = true)
        viewModelScope.launch {
            try {
                append()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The class only: provider messages and URLs can carry the password.
                Logger.getLogger(LiveGridViewModel::class.java.name)
                    .warning("Live page failed: ${e::class.simpleName}")
                _state.update { it.copy(failed = true) }
            } finally {
                _state.update { it.copy(loading = false) }
            }
        }
    }

    fun retry() {
        if (!_state.value.failed) return
        _state.update { it.copy(failed = false) }
        loadMore()
    }

    private suspend fun append() {
        repeat(MAX_EMPTY_PAGES) {
            val (channels, hasMore) = page(nextPage)
            nextPage++
            val before = _state.value.channels
            val after = (before + channels).distinctBy { it.streamId }
            _state.update { it.copy(channels = after, atEnd = !hasMore) }
            if (after.size > before.size || !hasMore) return
        }
        _state.update { it.copy(atEnd = true) }
    }
}
