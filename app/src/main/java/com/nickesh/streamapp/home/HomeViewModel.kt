package com.nickesh.streamapp.home

import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nickesh.streamapp.data.HomeLoad
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.TitleDetails
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TICK_MS = 250L

typealias TitleKey = Pair<Kind, Int>

val PlayableTitle.key: TitleKey get() = summary.kind to summary.tmdbId

class HomeViewModel(
    private val loadHome: suspend () -> HomeLoad,
    private val loadDetails: suspend (tmdbId: Int, kind: Kind) -> TitleDetails,
) : ViewModel() {
    private val _load = MutableStateFlow<HomeLoad>(HomeLoad.Loading)
    val load: StateFlow<HomeLoad> = _load.asStateFlow()

    private val _state = MutableStateFlow(initialHomeState(0, 0, now()))
    val state: StateFlow<HomeState> = _state.asStateFlow()

    private val _details = MutableStateFlow<Map<TitleKey, TitleDetails>>(emptyMap())
    val details: StateFlow<Map<TitleKey, TitleDetails>> = _details.asStateFlow()

    private val fetching = mutableSetOf<TitleKey>()

    init {
        fetchHome()
        // Ticks only while the home screen is collecting, so no panel opens behind another screen.
        viewModelScope.launch {
            _state.subscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { watched ->
                if (watched) send(HomeEvent.Resume(now()))
                while (watched) {
                    delay(TICK_MS)
                    send(HomeEvent.Tick(now()))
                }
            }
        }
    }

    fun send(e: HomeEvent) {
        val old = _state.value
        val new = reduce(old, e)
        _state.value = new
        val content = (_load.value as? HomeLoad.Ready)?.content ?: return
        if (new.slide != old.slide) fetchDetails(content.slides.getOrNull(new.slide))
        if (new.panelOpen && (!old.panelOpen || new.thumb != old.thumb)) {
            fetchDetails(content.popular.getOrNull(new.thumb))
        }
    }

    fun retry() {
        if (_load.value is HomeLoad.Failed) fetchHome()
    }

    private fun fetchHome() {
        _load.value = HomeLoad.Loading
        viewModelScope.launch {
            val result = loadHome()
            if (result is HomeLoad.Ready) {
                val content = result.content
                _state.value = initialHomeState(content.slides.size, content.popular.size, now())
                // All of them now, so each logo is known before its slide shows.
                content.slides.forEach(::fetchDetails)
            }
            _load.value = result
        }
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
                // The class only: request URLs carry the API key.
                Log.w("HomeViewModel", "Details failed: ${e::class.simpleName}")
            } finally {
                fetching.remove(key)
            }
        }
    }

    private fun now() = SystemClock.elapsedRealtime()
}
