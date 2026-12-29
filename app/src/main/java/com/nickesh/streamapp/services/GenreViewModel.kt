package com.nickesh.streamapp.services

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.home.key
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// A genre the provider barely carries would otherwise page through all of TMDB.
private const val MAX_EMPTY_PAGES = 10

data class GridState(
    val titles: List<PlayableTitle> = emptyList(),
    val loading: Boolean = false,
    val atEnd: Boolean = false,
    val failed: Boolean = false,
)

/** Everything the provider carries in one genre, a page at a time. */
class GenreViewModel(
    private val kind: Kind,
    private val genreId: Int,
    private val page: suspend (Kind, Int, Int) -> Pair<List<PlayableTitle>, Boolean>,
) : ViewModel() {
    private val _state = MutableStateFlow(GridState())
    val state: StateFlow<GridState> = _state.asStateFlow()

    private var nextPage = 1

    init {
        loadMore()
    }

    /**
     * Appends the next titles. A page that adds none is passed over, as the screen only asks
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
                // The class only: request URLs carry the API key and the password.
                Logger.getLogger(GenreViewModel::class.java.name)
                    .warning("Genre page failed: ${e::class.simpleName}")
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
            val (titles, hasMore) = page(kind, genreId, nextPage)
            nextPage++
            val before = _state.value.titles
            val after = (before + titles).distinctBy { it.key }
            _state.update { it.copy(titles = after, atEnd = !hasMore) }
            if (after.size > before.size || !hasMore) return
        }
        _state.update { it.copy(atEnd = true) }
    }
}
