package com.nickesh.streamapp.data

import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_SLIDES = 6
private const val TMDB_FAILED = "Can't reach the movie database. Check the connection and try again."
private const val PROVIDER_FAILED =
    "Can't reach your TV provider. Check the connection and try again."

data class HomeContent(val slides: List<PlayableTitle>, val popular: List<PlayableTitle>)

sealed interface HomeLoad {
    object Loading : HomeLoad
    data class Ready(val content: HomeContent) : HomeLoad
    data class Failed(val message: String) : HomeLoad
}

/** The home screen's titles: what TMDB says is hot, narrowed to what the provider can play. */
class HomeRepository(private val tmdb: TmdbClient, private val catalog: ProviderCatalog) {

    suspend fun load(): HomeLoad {
        val (trending, popular) = attempt { tmdb.trendingToday() to tmdb.popular() }
            ?: return HomeLoad.Failed(TMDB_FAILED)
        val entries = attempt { catalog.entries() } ?: return HomeLoad.Failed(PROVIDER_FAILED)
        // Indexing tens of thousands of entries is too slow for the caller's thread.
        return withContext(Dispatchers.Default) {
            val matcher = CatalogMatcher(entries)
            HomeLoad.Ready(
                HomeContent(
                    slides = matcher.playable(trending).take(MAX_SLIDES),
                    popular = matcher.playable(popular),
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
