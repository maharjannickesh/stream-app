package com.nickesh.streamapp.services

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nickesh.streamapp.data.BrowseCache
import com.nickesh.streamapp.data.CategoryHome
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.TitleDetails
import com.nickesh.streamapp.home.TitleKey
import com.nickesh.streamapp.home.key
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface CategoryLoad {
    data object Loading : CategoryLoad
    data class Ready(val home: CategoryHome) : CategoryLoad
    data class Failed(val message: String) : CategoryLoad
}

/** How a refresh the user asked for turned out. */
enum class RefreshOutcome { UPDATED, NO_CHANGES, FAILED }

/**
 * The Movies or Series page and which hero slide is up. The cached page is shown at once and brought
 * up to date behind it; without one, the page fills in as [stream] delivers it.
 */
class CategoryViewModel(
    private val kind: Kind,
    private val cache: BrowseCache,
    private val stream: (Kind) -> Flow<CategoryHome>,
    /** The page from a freshly fetched catalog. */
    private val refreshHome: suspend (Kind) -> CategoryHome,
    private val loadDetails: suspend (tmdbId: Int, kind: Kind) -> TitleDetails,
    private val reduceMotion: () -> Boolean,
    private val advanceMs: Long = 8000L,
    private val io: CoroutineDispatcher = Dispatchers.IO,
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

    // No replay: an outcome nobody is there to see is dropped.
    private val _refreshResult = MutableSharedFlow<RefreshOutcome>(extraBufferCapacity = 1)
    /** One outcome for each refresh the user asked for. */
    val refreshResult: SharedFlow<RefreshOutcome> = _refreshResult.asSharedFlow()

    private val _refreshing = MutableStateFlow(false)
    /** True while a refresh the user asked for has yet to report. */
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private var loadJob: Job? = null
    private var refreshJob: Job? = null
    private var libraryGeneration = 0
    /** Whether the refresh under way was asked for, and so has to say how it went. */
    private var reportRefresh = false

    val motionReduced: Boolean get() = reduceMotion()

    private val hero: List<PlayableTitle>
        get() = (_state.value as? CategoryLoad.Ready)?.home?.hero.orEmpty()

    init {
        fetch()
        // Advances only while the screen is collecting, so it stands still behind another screen.
        viewModelScope.launch {
            val watched = _heroIndex.subscriptionCount.map { it > 0 }.distinctUntilChanged()
            // Only a change of slides restarts the timer, not a rail arriving below them.
            val slides = _state.map { (it as? CategoryLoad.Ready)?.home?.hero }.distinctUntilChanged()
            combine(watched, slides, steps) { isWatched, _, _ -> isWatched }.collectLatest {
                while (it && hero.size > 1) {
                    delay(advanceMs)
                    if (!reduceMotion()) showSlide((_heroIndex.value + 1) % hero.size)
                }
            }
        }
    }

    fun stepHero(delta: Int) {
        val size = hero.size
        if (size == 0) return
        showSlide((_heroIndex.value + delta).mod(size))
        steps.update { it + 1 }
    }

    /** Fetches the section afresh, leaving what is on screen up meanwhile. */
    fun refresh() {
        reportRefresh = true
        _refreshing.value = true
        startRefresh()
    }

    /**
     * Brings the page up to library [generation], saying nothing about how it went. Asking again
     * for the same one does nothing.
     */
    fun refreshLibrary(generation: Int) {
        if (generation == libraryGeneration) return
        libraryGeneration = generation
        // One still running may be matching against the library this one replaces. A refresh the
        // user asked for is still reported, by the run that takes its place.
        refreshJob?.cancel()
        startRefresh()
    }

    fun retry() {
        if (_state.value == CategoryLoad.Loading || refreshJob?.isActive == true) return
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

    private fun showSlide(index: Int) {
        _heroIndex.value = index
        fetchDetails(hero.getOrNull(index))
    }

    private fun fetch() {
        loadJob = viewModelScope.launch {
            val cached = withContext(io) { cache.read(kind) }
            if (cached != null) {
                show(cached)
                startRefresh()
            } else {
                loadProgressively()
            }
        }
    }

    /** Only a page that arrived whole is cached. */
    private suspend fun loadProgressively() {
        try {
            var last: CategoryHome? = null
            stream(kind).collect { home ->
                if (!home.isEmpty()) {
                    show(home)
                    last = home
                }
            }
            last?.let { save(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            warn("Load failed", e)
        }
        if (_state.value !is CategoryLoad.Ready) {
            _state.value = CategoryLoad.Failed(failureMessage())
        }
    }

    /** One at a time: asking again while one runs shares its outcome. */
    private fun startRefresh() {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            // A first load still under way finishes first, so it cannot overwrite the fresher page.
            loadJob?.join()
            val outcome = runRefresh()
            if (reportRefresh) {
                reportRefresh = false
                _refreshing.value = false
                _refreshResult.emit(outcome)
            }
        }
    }

    private suspend fun runRefresh(): RefreshOutcome {
        val fresh = try {
            refreshHome(kind)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            warn("Refresh failed", e)
            return RefreshOutcome.FAILED
        }
        // Left the screen while a call that cannot be interrupted was finishing.
        currentCoroutineContext().ensureActive()
        val old = (_state.value as? CategoryLoad.Ready)?.home
        if (fresh.isEmpty() || (old != null && fresh.isMissingPartOf(old))) {
            return RefreshOutcome.FAILED
        }
        val unchanged = old != null && old.titleIds() == fresh.titleIds()
        show(fresh)
        save(fresh)
        return if (unchanged) RefreshOutcome.NO_CHANGES else RefreshOutcome.UPDATED
    }

    /** Puts [home] on screen, staying on the same slide if it is still there. */
    private fun show(home: CategoryHome) {
        val current = hero.getOrNull(_heroIndex.value)?.key
        val found = home.hero.indexOfFirst { it.key == current }
        _heroIndex.value =
            if (found >= 0) found else _heroIndex.value.coerceIn(0, maxOf(0, home.hero.lastIndex))
        _state.value = CategoryLoad.Ready(home)
        // All of them now, so each logo is known before its slide shows.
        home.hero.forEach(::fetchDetails)
    }

    private suspend fun save(home: CategoryHome) = withContext(io) { cache.write(kind, home) }

    private fun CategoryHome.isEmpty() = hero.isEmpty() && rails.isEmpty()

    /** A listing that failed is left out, so a hero or rail gone missing marks a partial result. */
    private fun CategoryHome.isMissingPartOf(old: CategoryHome): Boolean {
        val ids = rails.mapTo(mutableSetOf()) { it.id }
        return (hero.isEmpty() && old.hero.isNotEmpty()) || old.rails.any { it.id !in ids }
    }

    private fun CategoryHome.titleIds(): Set<TitleKey> =
        (hero + rails.flatMap { it.titles }).mapTo(mutableSetOf()) { it.key }

    private fun failureMessage(): String {
        val what = if (kind == Kind.MOVIE) "movies" else "series"
        return "Couldn't load $what. Check your connection and try again."
    }

    /** The class only: request URLs carry the API key and the password. */
    private fun warn(what: String, e: Exception) {
        Logger.getLogger(CategoryViewModel::class.java.name).warning("$what: ${e::class.simpleName}")
    }
}
