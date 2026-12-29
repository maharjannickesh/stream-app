package com.nickesh.streamapp.services

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nickesh.streamapp.data.CategoryHome
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.TitleDetails
import com.nickesh.streamapp.home.TitleKey
import com.nickesh.streamapp.home.key
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface CategoryLoad {
    data object Loading : CategoryLoad
    data class Ready(val home: CategoryHome) : CategoryLoad
    data class Failed(val message: String) : CategoryLoad
}

/** The Movies or Series page: what [load] found, and which hero slide is up. */
class CategoryViewModel(
    private val kind: Kind,
    private val load: suspend (Kind) -> CategoryHome,
    private val loadDetails: suspend (tmdbId: Int, kind: Kind) -> TitleDetails,
    private val reduceMotion: () -> Boolean,
    private val advanceMs: Long = 8000L,
) : ViewModel() {
    private val _state = MutableStateFlow<CategoryLoad>(CategoryLoad.Loading)
    val state: StateFlow<CategoryLoad> = _state.asStateFlow()

    private val _heroIndex = MutableStateFlow(0)
    val heroIndex: StateFlow<Int> = _heroIndex.asStateFlow()

    private val _details = MutableStateFlow<Map<TitleKey, TitleDetails>>(emptyMap())
    val details: StateFlow<Map<TitleKey, TitleDetails>> = _details.asStateFlow()

    private val fetching = mutableSetOf<TitleKey>()

    /** Bumped by a manual step, to give the new slide its full time. */
    private val steps = MutableStateFlow(0)

    val motionReduced: Boolean get() = reduceMotion()

    private val hero: List<PlayableTitle>
        get() = (_state.value as? CategoryLoad.Ready)?.home?.hero.orEmpty()

    init {
        fetch()
        // Advances only while the screen is collecting, so it stands still behind another screen.
        viewModelScope.launch {
            val watched = _heroIndex.subscriptionCount.map { it > 0 }.distinctUntilChanged()
            combine(watched, _state, steps) { isWatched, _, _ -> isWatched }.collectLatest {
                while (it && hero.size > 1) {
                    delay(advanceMs)
                    if (!reduceMotion()) show((_heroIndex.value + 1) % hero.size)
                }
            }
        }
    }

    fun stepHero(delta: Int) {
        val size = hero.size
        if (size == 0) return
        show((_heroIndex.value + delta).mod(size))
        steps.update { it + 1 }
    }

    fun retry() {
        if (_state.value == CategoryLoad.Loading) return
        _state.value = CategoryLoad.Loading
        _heroIndex.value = 0
        fetch()
    }

    /** Details only add to what is already on screen, so a failure is retried on the next visit. */
    private fun fetchDetails(title: PlayableTitle?) {
        val key = title?.key ?: return
        if (key in _details.value || !fetching.add(key)) return
        viewModelScope.launch {
            try {
                val details = loadDetails(key.second, key.first)
                _details.update { it + (key to details) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                warn("Details failed", e)
            } finally {
                fetching.remove(key)
            }
        }
    }

    private fun show(index: Int) {
        _heroIndex.value = index
        fetchDetails(hero.getOrNull(index))
    }

    private fun fetch() {
        viewModelScope.launch {
            val home = try {
                load(kind)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                warn("Load failed", e)
                null
            }
            _state.value = if (home == null || (home.hero.isEmpty() && home.rails.isEmpty())) {
                CategoryLoad.Failed(failureMessage())
            } else {
                CategoryLoad.Ready(home)
            }
            // All of them now, so each logo is known before its slide shows.
            hero.forEach(::fetchDetails)
        }
    }

    private fun failureMessage(): String {
        val what = if (kind == Kind.MOVIE) "movies" else "series"
        return "Couldn't load $what. Check your connection and try again."
    }

    /** The class only: request URLs carry the API key and the password. */
    private fun warn(what: String, e: Exception) {
        Logger.getLogger(CategoryViewModel::class.java.name).warning("$what: ${e::class.simpleName}")
    }
}
