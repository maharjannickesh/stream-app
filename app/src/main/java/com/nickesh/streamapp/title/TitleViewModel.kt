package com.nickesh.streamapp.title

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nickesh.streamapp.data.EpisodeMeta
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.ProviderEntry
import com.nickesh.streamapp.data.ProviderEpisode
import com.nickesh.streamapp.data.TitleDetails
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** How many copies of a series are asked for episodes before giving up. */
private const val MAX_SOURCES_TRIED = 3

sealed interface Episodes {
    object Loading : Episodes
    object Unavailable : Episodes
    object Failed : Episodes
    data class Ready(val bySeason: Map<Int, List<ProviderEpisode>>) : Episodes {
        val seasons: List<Int> = bySeason.keys.sorted()

        /** The first numbered season; season 0 holds specials. */
        val firstSeason: Int = seasons.firstOrNull { it > 0 } ?: seasons.first()
    }
}

data class TitleUiState(
    val details: TitleDetails? = null,
    /** The details request has finished, successfully or not. */
    val detailsDone: Boolean = false,
    val episodes: Episodes = Episodes.Loading,
    val season: Int = 0,
    val meta: Map<Int, List<EpisodeMeta>> = emptyMap(),
    /** The episode number last focused in [season]; null until one is. */
    val focusedEpisode: Int? = null,
)

class TitleViewModel(
    val title: PlayableTitle,
    private val loadDetails: suspend (tmdbId: Int, kind: Kind) -> TitleDetails,
    private val loadSeason: suspend (tmdbId: Int, season: Int) -> List<EpisodeMeta>,
    private val loadEpisodes: suspend (seriesId: Int) -> Map<Int, List<ProviderEpisode>>,
    val movieUrl: (ProviderEntry) -> String,
    val episodeUrl: (ProviderEpisode) -> String,
) : ViewModel() {
    private val summary = title.summary

    private val _state = MutableStateFlow(TitleUiState())
    val state: StateFlow<TitleUiState> = _state.asStateFlow()

    private var detailsJob: Job? = null
    private var episodesJob: Job? = null
    private val metaLoading = mutableSetOf<Int>()

    /** Fetches whatever is still missing, so calling it again retries what failed. */
    fun load() {
        if (_state.value.details == null && detailsJob?.isActive != true) {
            detailsJob = viewModelScope.launch {
                val details = attempt("Details") { loadDetails(summary.tmdbId, summary.kind) }
                _state.update { it.copy(details = details, detailsDone = true) }
            }
        }
        if (summary.kind != Kind.SERIES) return
        val episodes = _state.value.episodes
        if (episodes is Episodes.Ready) {
            loadMeta(_state.value.season)
        } else if (episodes != Episodes.Unavailable && episodesJob?.isActive != true) {
            _state.update { it.copy(episodes = Episodes.Loading) }
            episodesJob = viewModelScope.launch { fetchEpisodes() }
        }
    }

    fun selectSeason(season: Int) {
        if (season == _state.value.season) return
        _state.update { it.copy(season = season, focusedEpisode = null) }
        loadMeta(season)
    }

    fun focusEpisode(number: Int) {
        _state.update { it.copy(focusedEpisode = number) }
    }

    private suspend fun fetchEpisodes() {
        var failed = false
        for (source in title.sources.take(MAX_SOURCES_TRIED)) {
            val bySeason = attempt("Episodes") { loadEpisodes(source.id) }
            if (bySeason == null) {
                failed = true
            } else if (bySeason.isNotEmpty()) {
                val ready = Episodes.Ready(bySeason)
                _state.update { it.copy(episodes = ready, season = ready.firstSeason) }
                loadMeta(ready.firstSeason)
                return
            }
        }
        _state.update { it.copy(episodes = if (failed) Episodes.Failed else Episodes.Unavailable) }
    }

    /** Names, lengths and stills. Episodes play without them, so a failure only leaves them out. */
    private fun loadMeta(season: Int) {
        if (season in _state.value.meta || !metaLoading.add(season)) return
        viewModelScope.launch {
            val meta = attempt("Season") { loadSeason(summary.tmdbId, season) }
            if (meta != null) _state.update { it.copy(meta = it.meta + (season to meta)) }
            metaLoading.remove(season)
        }
    }

    private suspend fun <T> attempt(what: String, block: suspend () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The class only: request URLs carry the API key and the provider password.
            Log.w("TitleViewModel", "$what failed: ${e::class.simpleName}")
            null
        }
}
