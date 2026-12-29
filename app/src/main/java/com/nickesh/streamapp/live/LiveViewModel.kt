package com.nickesh.streamapp.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nickesh.streamapp.data.AdultFilter
import com.nickesh.streamapp.data.AdultGate
import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.data.ContentSection
import com.nickesh.streamapp.data.NowPlaying
import com.nickesh.streamapp.data.Region
import com.nickesh.streamapp.data.SavedChannel
import com.nickesh.streamapp.services.RefreshOutcome
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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
 * The Live TV landing: what [load] found, which channel the hero is showing, and what is on it. A
 * landing shown from the cache is brought up to date behind it with [refreshHome]. The guide and
 * artwork are asked for the focused channel only. Favorites and recents block on disk, so they are
 * only touched on [io]. The landing is loaded again when the adult gate changes, and while it is
 * shut adult-named channels and those of [adultCategories] are left off the saved rails. Until
 * those categories have once been read, a shut gate leaves the rails empty.
 */
class LiveViewModel(
    private val load: suspend () -> LiveHome,
    private val reduceMotion: () -> Boolean = { false },
    private val nowPlayingOf: suspend (Channel) -> NowPlaying? = { null },
    private val backdropOf: suspend (String) -> String? = { null },
    private val loadFavorites: suspend () -> List<SavedChannel> = { emptyList() },
    private val loadRecents: suspend () -> List<SavedChannel> = { emptyList() },
    private val toggleFavorite: suspend (SavedChannel) -> Unit = {},
    private val isFavorite: suspend (Int) -> Boolean = { false },
    private val recordRecent: suspend (SavedChannel) -> Unit = {},
    private val isSecretUrl: (String) -> Boolean = { false },
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** The landing as the provider has it now. */
    private val refreshHome: suspend () -> LiveHome = load,
    /** Whether [load] can answer from the cache. */
    private val isCached: suspend () -> Boolean = { false },
    /** The moment to [invalidate] as of. */
    private val invalidationMark: () -> Long = { 0L },
    /** Makes the pages under the landing fetch again the channels cached before a moment. */
    private val invalidate: suspend (Long) -> Unit = {},
    /** The categories whose channels a shut gate hides. */
    private val adultCategories: suspend () -> Set<String> = { emptySet() },
) : ViewModel() {
    private val _state = MutableStateFlow<LiveLoad>(LiveLoad.Loading)
    val state: StateFlow<LiveLoad> = _state.asStateFlow()

    private val _focused = MutableStateFlow<Channel?>(null)
    val focused: StateFlow<Channel?> = _focused.asStateFlow()

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    private val _heroBackdrop = MutableStateFlow<String?>(null)
    val heroBackdrop: StateFlow<String?> = _heroBackdrop.asStateFlow()

    private val _favorites = MutableStateFlow<List<SavedChannel>>(emptyList())
    val favorites: StateFlow<List<SavedChannel>> = _favorites.asStateFlow()

    private val _recents = MutableStateFlow<List<SavedChannel>>(emptyList())
    val recents: StateFlow<List<SavedChannel>> = _recents.asStateFlow()

    /** Whether the focused channel is a favorite, as the store has it. */
    private val _heroFavorite = MutableStateFlow(false)
    val heroFavorite: StateFlow<Boolean> = _heroFavorite.asStateFlow()

    // No replay: an outcome nobody is there to see is dropped.
    private val _refreshResult = MutableSharedFlow<RefreshOutcome>(extraBufferCapacity = 1)
    /** One outcome for each refresh the user asked for. */
    val refreshResult: SharedFlow<RefreshOutcome> = _refreshResult.asSharedFlow()

    private val _refreshing = MutableStateFlow(false)
    /** True while a refresh the user asked for has yet to report. */
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private var loadJob: Job? = null
    private var refreshJob: Job? = null
    /** Whether the refresh under way was asked for, and so has to say how it went. */
    private var reportRefresh = false

    /** [adultCategories] as last read; null if it never has been. */
    private var knownAdult: Set<String>? = null

    private var enrichment: Job? = null
    private var favoriteCheck: Job? = null
    // Keeps writes in the order they were asked for, and each list as new as the last of them.
    private val shelfLock = Mutex()

    val motionReduced: Boolean get() = reduceMotion()

    init {
        fetch()
        updateShelves {}
        onGateChange(::reload)
    }

    fun onFocus(ch: Channel?) {
        enrichment?.cancel()
        // At once, so one channel's programme never shows under another's name.
        _nowPlaying.value = null
        _heroBackdrop.value = null
        if (ch?.streamId != _focused.value?.streamId) _heroFavorite.value = false
        _focused.value = ch
        if (ch != null) enrichment = enrich(ch)
        refreshHeroFavorite()
    }

    /** The star changes only once the store has been read back, so a failed write shows as none. */
    fun onToggleFavorite(channel: Channel) {
        val saved = channel.toSaved(isSecretUrl)
        updateShelves { toggleFavorite(saved) }
    }

    fun onPlayed(channel: Channel) {
        val saved = channel.toSaved(isSecretUrl)
        updateShelves { recordRecent(saved) }
    }

    /** Plays [channel] through [start] and records it: every surface that plays goes through here. */
    fun play(channel: Channel, start: (Channel) -> Unit) {
        onPlayed(channel)
        start(channel)
    }

    /** Reads the stores again: a view model for other regions may have written them since. */
    fun refreshShelves() = updateShelves {}

    /**
     * Fetches the landing afresh, leaving what is on screen up meanwhile, and has the pages under it
     * fetch again when next opened.
     */
    fun refresh() {
        reportRefresh = true
        _refreshing.value = true
        startRefresh()
    }

    /**
     * For each time the page is opened: looks quietly for channels added since it was last loaded.
     * A load still under way sees to that itself.
     */
    fun revalidate() {
        if (loadJob?.isActive != true && _state.value is LiveLoad.Ready) startRefresh()
    }

    fun retry() {
        if (_state.value == LiveLoad.Loading || refreshJob?.isActive == true) return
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

    /** Runs [change] on the stores, then shows what they hold. */
    private fun updateShelves(change: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                shelfLock.withLock {
                    withContext(io) { change() }
                    val favorites = withContext(io) { loadFavorites() }
                    val recents = withContext(io) { loadRecents() }
                    // A failure leaves the last answer standing.
                    attempt("Adult categories") { adultCategories() }?.let { knownAdult = it }
                    _favorites.value = favorites.allowed()
                    _recents.value = recents.allowed()
                }
                refreshHeroFavorite()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.getLogger(LiveViewModel::class.java.name)
                    .warning("Saved channels failed: ${e::class.simpleName}")
            }
        }
    }

    private fun refreshHeroFavorite() {
        favoriteCheck?.cancel()
        val id = _focused.value?.streamId ?: return
        favoriteCheck = viewModelScope.launch {
            try {
                val favorite = withContext(io) { isFavorite(id) }
                ensureActive()
                _heroFavorite.value = favorite
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.getLogger(LiveViewModel::class.java.name)
                    .warning("Favorite check failed: ${e::class.simpleName}")
            }
        }
    }

    /** A saved channel's name does not tell its category's, so with none known none can be shown. */
    private fun List<SavedChannel>.allowed(): List<SavedChannel> {
        if (AdultGate.unlocked.value) return this
        val adult = knownAdult ?: return emptyList()
        return filterNot { it.categoryId in adult || AdultFilter.isAdult(it.name) }
    }

    /** Shows the landing as the gate now has it, from what is cached. */
    private fun reload(unlocked: Boolean) {
        loadJob?.cancel()
        refreshJob?.cancel()
        if (!unlocked) {
            // At once: nothing revealed stays up while the reload runs.
            _state.value = LiveLoad.Loading
            onFocus(null)
            _favorites.value = _favorites.value.allowed()
            _recents.value = _recents.value.allowed()
        }
        updateShelves {}
        fetch(revalidateCached = false)
        // One the user asked for still has to report.
        if (reportRefresh) startRefresh()
    }

    private fun fetch(revalidateCached: Boolean = true) {
        loadJob = viewModelScope.launch {
            val cached = attempt("Cache check") { withContext(io) { isCached() } } == true
            val home = attempt("Load") { load() }
            // Replaced while it could not be interrupted.
            ensureActive()
            if (home == null || home.isEmpty()) {
                _state.value = LiveLoad.Failed
            } else {
                _state.value = LiveLoad.Ready(home)
                // The categories can be read now, if they could not be for the rails.
                if (knownAdult == null) updateShelves {}
                // A landing that was just fetched needs no second look.
                if (cached && revalidateCached) startRefresh()
            }
        }
    }

    /** One at a time: asking again while one runs shares its outcome. */
    private fun startRefresh() {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            // A first load still under way finishes first, so it cannot overwrite the fresher page.
            loadJob?.join()
            // Taken first, so that what this fetch writes is not itself invalidated.
            val since = invalidationMark()
            val fetched = runRefresh()
            if (reportRefresh) {
                // The landing is only a sample, so it cannot say that nothing under it changed.
                val done = fetched && attempt("Invalidate") { invalidate(since) } != null
                val outcome = if (done) RefreshOutcome.UPDATED else RefreshOutcome.FAILED
                reportRefresh = false
                _refreshing.value = false
                _refreshResult.emit(outcome)
            }
        }
    }

    /** Whether a whole landing was fetched and is now on screen. */
    private suspend fun runRefresh(): Boolean {
        val fresh = attempt("Refresh") { refreshHome() } ?: return false
        // Left the screen while a call that cannot be interrupted was finishing.
        currentCoroutineContext().ensureActive()
        val old = (_state.value as? LiveLoad.Ready)?.home
        if (fresh.isEmpty() || (old != null && fresh.isMissingPartOf(old))) return false
        _state.value = LiveLoad.Ready(fresh)
        if (knownAdult == null) updateShelves {}
        return true
    }

    private fun LiveHome.isEmpty() = sections.isEmpty() && countries.isEmpty()

    /** A category that could not be loaded is left out, so a section gone missing marks a partial. */
    private fun LiveHome.isMissingPartOf(old: LiveHome): Boolean {
        val types = sections.mapTo(mutableSetOf()) { it.type }
        return (countries.isEmpty() && old.countries.isNotEmpty()) ||
            old.sections.any { it.type !in types }
    }

    /** Null if [block] failed. Cancellation is not a failure and passes through. */
    private inline fun <T> attempt(what: String, block: () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The class only: provider messages and URLs can carry the password.
            Logger.getLogger(LiveViewModel::class.java.name)
                .warning("$what failed: ${e::class.simpleName}")
            null
        }
}
