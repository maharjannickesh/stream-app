package com.nickesh.streamapp.data

import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

const val POPULAR_LIMIT = 10
private const val MAX_SLIDES = 6
// Bounds the images the screensaver holds on a low-memory TV.
private const val MAX_SCREENSAVER_TITLES = 24
private const val TMDB_FAILED = "Can't reach the movie database. Check the connection and try again."
private const val PROVIDER_FAILED =
    "Can't reach your TV provider. Check the connection and try again."
private const val PROVIDER_REJECTED =
    "Your TV provider sign-in was rejected. Check your provider username and password."

@Serializable
data class HomeContent(
    val slides: List<PlayableTitle>,
    val popular: List<PlayableTitle>,
    /** More of trending than [slides] holds. Empty in a cache written before this was kept. */
    val screensaverTitles: List<PlayableTitle> = emptyList(),
)

sealed interface HomeLoad {
    object Loading : HomeLoad
    data class Ready(val content: HomeContent) : HomeLoad
    data class Failed(val message: String) : HomeLoad
}

/** The home screen's titles: what TMDB says is hot, narrowed to what the provider can play. */
class HomeRepository(private val tmdb: TmdbClient, private val index: CatalogIndex) {

    /** For callers and tests that are not sharing an index: reads the catalog through its own. */
    constructor(tmdb: TmdbClient, catalog: ProviderCatalog) : this(tmdb, CatalogIndex(catalog::entries))

    suspend fun load(): HomeLoad {
        val (trending, popular) = attempt { tmdb.trendingToday() to tmdb.popular() }
            ?: return HomeLoad.Failed(TMDB_FAILED)
        var rejected = false
        // Shared with the browse sections, so the catalog is indexed once, not once per screen.
        val matcher = attempt {
            try {
                index.matcher()
            } catch (e: XtreamAuthException) {
                rejected = true
                throw e
            }
        } ?: return HomeLoad.Failed(if (rejected) PROVIDER_REJECTED else PROVIDER_FAILED)
        return withContext(Dispatchers.Default) {
            val playableTrending = matcher.playable(trending)
            HomeLoad.Ready(
                HomeContent(
                    slides = playableTrending.take(MAX_SLIDES),
                    popular = matcher.playable(popular).take(POPULAR_LIMIT),
                    screensaverTitles = playableTrending.take(MAX_SCREENSAVER_TITLES),
                ),
            )
        }
    }

    private fun CatalogMatcher.playable(titles: List<TitleSummary>): List<PlayableTitle> =
        titles.distinctBy { it.kind to it.tmdbId }.mapNotNull { title ->
            match(title).takeIf { it.isNotEmpty() }?.let { PlayableTitle(title, it) }
        }

    /** Null if [block] failed in any way. Cancellation is not a failure and passes through. */
    private inline fun <T> attempt(block: () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The class only: provider messages and URLs can carry the password.
            Logger.getLogger(HomeRepository::class.java.name)
                .warning("Home load failed: ${e::class.simpleName}")
            null
        }
}
