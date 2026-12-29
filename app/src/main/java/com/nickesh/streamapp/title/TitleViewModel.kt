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
import com.nickesh.streamapp.player.PlayerSource
import com.nickesh.streamapp.player.sourceLabel
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** How many copies of a series are asked for episodes before giving up. */
private const val MAX_SOURCES_TRIED = 3

/** How many copies of a series are asked for episodes, to offer the player a choice of them. */
private const val MAX_EPISODE_SOURCES = 8

sealed interface Episodes {
    object Loading : Episodes
    object Unavailable : Episodes
    object Failed : Episodes
    data class Ready(val bySeason: Map<Int, List<ProviderEpisode>>) : Episodes {
        val seasons: List<Int> = bySeason.keys.sorted()
        val firstSeason: Int = TitleLogic.firstSeason(seasons)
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
    /** The episodes of each copy of the series that has answered, by its provider id. */
    private val episodesBySource = mutableMapOf<Int, Map<Int, List<ProviderEpisode>>>()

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

    /** The copies of [episode] known so far, in the order of the series' sources. */
    fun episodeSources(episode: ProviderEpisode): List<PlayerSource> =
        title.sources.mapNotNull { source ->
            episodesBySource[source.id]?.get(episode.season)
                ?.firstOrNull { it.number == episode.number }
                ?.let { PlayerSource(sourceLabel(source), episodeUrl(it)) }
        }

    private suspend fun fetchEpisodes() {
        var failed = false
        for (source in title.sources.take(MAX_SOURCES_TRIED)) {
            val bySeason = attempt("Episodes") { loadEpisodes(source.id) }
            if (bySeason == null) {
                failed = true
                continue
            }
            episodesBySource[source.id] = bySeason
            if (bySeason.isNotEmpty()) {
                val ready = Episodes.Ready(bySeason)
                _state.update { it.copy(episodes = ready, season = ready.firstSeason) }
                loadMeta(ready.firstSeason)
                loadOtherSources()
                return
            }
        }
        _state.update { it.copy(episodes = if (failed) Episodes.Failed else Episodes.Unavailable) }
    }

    /** One at a time and behind the page, which does not wait for them. */
    private fun loadOtherSources() {
        viewModelScope.launch {
            for (source in title.sources.take(MAX_EPISODE_SOURCES)) {
                if (source.id in episodesBySource) continue
                attempt("Episodes") { loadEpisodes(source.id) }
                    ?.let { episodesBySource[source.id] = it }
            }
        }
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
