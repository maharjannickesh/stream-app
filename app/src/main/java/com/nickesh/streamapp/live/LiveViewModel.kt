package com.nickesh.streamapp.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.data.ContentSection
import com.nickesh.streamapp.data.NowPlaying
import com.nickesh.streamapp.data.Region
import com.nickesh.streamapp.data.SavedChannel
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
 * The Live TV landing: what [load] found, which channel the hero is showing, and what is on it. The
 * guide and artwork are asked for the focused channel only. Favorites and recents block on disk, so
 * they are only touched on [io].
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

    private var enrichment: Job? = null
    private var favoriteCheck: Job? = null
    // Keeps writes in the order they were asked for, and each list as new as the last of them.
    private val shelfLock = Mutex()

    val motionReduced: Boolean get() = reduceMotion()

    init {
        fetch()
        updateShelves {}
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

    /** Runs [change] on the stores, then shows what they hold. */
    private fun updateShelves(change: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                shelfLock.withLock {
                    withContext(io) { change() }
                    _favorites.value = withContext(io) { loadFavorites() }
                    _recents.value = withContext(io) { loadRecents() }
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
