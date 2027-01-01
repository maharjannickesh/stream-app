package com.nickesh.streamapp.home

import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nickesh.streamapp.data.HomeCache
import com.nickesh.streamapp.data.HomeContent
import com.nickesh.streamapp.data.HomeLoad
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.ResumeItem
import com.nickesh.streamapp.data.ResumeStore
import com.nickesh.streamapp.data.TitleDetails
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TICK_MS = 250L

typealias TitleKey = Pair<Kind, Int>

val PlayableTitle.key: TitleKey get() = summary.kind to summary.tmdbId

/** Where the title at [oldIndex] is now, or the same position if it has gone. */
private fun rebindIndex(
    oldIndex: Int,
    oldList: List<PlayableTitle>,
    newList: List<PlayableTitle>,
): Int {
    val key = oldList.getOrNull(oldIndex)?.key
    val found = newList.indexOfFirst { it.key == key }
    return if (found >= 0) found else oldIndex.coerceIn(0, maxOf(0, newList.lastIndex))
}

class HomeViewModel(
    private val loadHome: suspend () -> HomeLoad,
    private val loadDetails: suspend (tmdbId: Int, kind: Kind) -> TitleDetails,
    private val cache: HomeCache,
    private val resumeStore: ResumeStore,
    private val reduceMotion: () -> Boolean,
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Drops what was kept for a title taken out of Continue Watching. Called on [io]. */
    private val purgeSubtitles: (String) -> Unit = {},
) : ViewModel() {
    private val _load = MutableStateFlow<HomeLoad>(HomeLoad.Loading)
    val load: StateFlow<HomeLoad> = _load.asStateFlow()

    private val _state = MutableStateFlow(initialHomeState(0, 0, now()))
    val state: StateFlow<HomeState> = _state.asStateFlow()

    private val _details = MutableStateFlow<Map<TitleKey, TitleDetails>>(emptyMap())
    val details: StateFlow<Map<TitleKey, TitleDetails>> = _details.asStateFlow()

    private val _resumeItems = MutableStateFlow<List<ResumeItem>>(emptyList())
    /** Part-watched titles, most recent first. */
    val resumeItems: StateFlow<List<ResumeItem>> = _resumeItems.asStateFlow()

    private val fetching = mutableSetOf<TitleKey>()

    private var refreshJob: Job? = null
    private var libraryGeneration = 0

    /** For the loader, which shows before there is any [state] to carry it. */
    val motionReduced: Boolean get() = reduceMotion()

    init {
        refreshResumeItems()
        fetchHome()
        // Ticks only while the home screen is collecting, so no panel opens behind another screen.
        viewModelScope.launch {
            _state.subscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { watched ->
                if (watched) {
                    send(HomeEvent.Resume(now()))
                    // Back from the player, what was just watched has moved.
                    refreshResumeItems()
                }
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
        if (_load.value !is HomeLoad.Failed) return
        _load.value = HomeLoad.Loading
        fetchHome()
    }

    /**
     * Brings the page up to library [generation], behind what is on screen. Asking again for the
     * same one does nothing.
     */
    fun refreshLibrary(generation: Int) {
        if (generation == libraryGeneration) return
        libraryGeneration = generation
        refreshInBackground()
    }

    /** Forgets how far into the title under [key] playback got. */
    fun removeFromContinue(key: String) {
        viewModelScope.launch {
            withContext(io) {
                resumeStore.remove(key)
                purgeSubtitles(key)
            }
            refreshResumeItems()
        }
    }

    private fun refreshResumeItems() {
        viewModelScope.launch {
            _resumeItems.value = withContext(io) { resumeStore.inProgress() }
        }
    }

    /** Shows the cached home at once if there is one, and brings it up to date behind it. */
    private fun fetchHome() {
        viewModelScope.launch {
            val cached = withContext(io) { cache.read() }
            if (cached != null) {
                show(cached)
                _load.value = HomeLoad.Ready(cached)
                refreshInBackground()
            } else {
                val result = loadHome()
                if (result is HomeLoad.Ready) show(result.content)
                _load.value = result
                if (result is HomeLoad.Ready && !result.content.isEmpty()) save(result.content)
            }
        }
    }

    private fun show(content: HomeContent) {
        _state.value =
            initialHomeState(content.slides.size, content.popular.size, now(), reduceMotion())
        // All of them now, so each logo is known before its slide shows.
        content.slides.forEach(::fetchDetails)
    }

    /** A failed or empty refresh is ignored: what is on screen still works. */
    private fun refreshInBackground() {
        // One still running may be matching against the library this one replaces.
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val result = loadHome()
            if (result is HomeLoad.Ready && !result.content.isEmpty()) {
                applyRefresh(result.content)
                save(result.content)
            }
        }
    }

    private fun HomeContent.isEmpty() = slides.isEmpty() && popular.isEmpty()

    /** Swaps [content] in under the user, with the focus staying on the same titles. */
    private fun applyRefresh(content: HomeContent) {
        val old = (_load.value as? HomeLoad.Ready)?.content ?: return
        // Nothing moved, so the running dwell and slide timers are left alone.
        if (content == old) return
        if (content.slides == old.slides && content.popular == old.popular) {
            _load.value = HomeLoad.Ready(content)
            return
        }
        val slide = rebindIndex(_state.value.slide, old.slides, content.slides)
        val thumb = rebindIndex(_state.value.thumb, old.popular, content.popular)
        _load.value = HomeLoad.Ready(content)
        send(
            HomeEvent.Rebind(content.slides.size, content.popular.size, slide, thumb, now()),
        )
        content.slides.forEach(::fetchDetails)
        // The panel may now show another title at an unchanged position, which send() cannot see.
        if (_state.value.panelOpen) fetchDetails(content.popular.getOrNull(_state.value.thumb))
    }

    private suspend fun save(content: HomeContent) = withContext(io) { cache.write(content) }

    /** For titles shown off Home, so their logos are known too. */
    fun prefetchDetails(titles: List<PlayableTitle>) = titles.forEach(::fetchDetails)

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
}
