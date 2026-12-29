package com.nickesh.streamapp.data

import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

private const val MAX_HERO = 6
private const val RAIL_LIMIT = 10
// A genre the provider barely carries would otherwise page through all of TMDB.
private const val MAX_RAIL_PAGES = 2

@Serializable
data class GenreRail(val id: Int, val name: String, val titles: List<PlayableTitle>)

@Serializable
data class CategoryHome(val hero: List<PlayableTitle>, val rails: List<GenreRail>)

/** The TMDB listings the browse sections are built from. */
interface TitleSource {
    suspend fun trending(kind: Kind): List<TitleSummary>
    suspend fun discover(kind: Kind, genreId: Int, page: Int): TitlePage
    suspend fun search(kind: Kind, query: String, page: Int): TitlePage
}

/** The genre rails of a section, as TMDB genre ids and names, in screen order. */
fun defaultRails(kind: Kind): List<Pair<Int, String>> = when (kind) {
    Kind.MOVIE -> listOf(
        28 to "Action",
        35 to "Comedy",
        27 to "Horror",
        878 to "Science Fiction",
        53 to "Thriller",
        18 to "Drama",
        12 to "Adventure",
        16 to "Animation",
        10751 to "Family",
        10749 to "Romance",
    )
    Kind.SERIES -> listOf(
        10759 to "Action & Adventure",
        35 to "Comedy",
        18 to "Drama",
        10765 to "Sci-Fi & Fantasy",
        80 to "Crime",
        9648 to "Mystery",
        16 to "Animation",
        10762 to "Kids",
        10764 to "Reality",
        99 to "Documentary",
    )
}

/**
 * The Movies and Series sections: TMDB listings narrowed to what the provider can play.
 * [categoryHome], [categoryHomeStream] and [refresh] leave out whatever failed, so a section with
 * nothing in it means the screen could not load. [genrePage] and [search] throw, so that a pager
 * can tell a failure from the end.
 */
class ServicesRepository(
    private val source: TitleSource,
    private val entriesProvider: suspend () -> List<ProviderEntry>,
    private val railsFor: (Kind) -> List<Pair<Int, String>> = ::defaultRails,
    /** The catalog again, past any cache. */
    private val refreshEntries: suspend () -> List<ProviderEntry> = entriesProvider,
) {
    private val matcherLock = Mutex()
    private var cachedMatcher: CatalogMatcher? = null

    suspend fun categoryHome(kind: Kind): CategoryHome = categoryHomeStream(kind).last()

    /**
     * The section as it arrives: the hero alone, then again each time a rail with something in it
     * resolves, with the rails so far in screen order. The last value is the complete section.
     */
    fun categoryHomeStream(kind: Kind): Flow<CategoryHome> = flow {
        val matcher = attempt { matcher() }
        if (matcher == null) {
            emit(CategoryHome(emptyList(), emptyList()))
            return@flow
        }
        coroutineScope {
            val hero = async {
                attempt { matcher.playable(source.trending(kind)).take(MAX_HERO) }.orEmpty()
            }
            val genres = railsFor(kind)
            val resolved = Channel<Pair<Int, GenreRail>>(Channel.UNLIMITED)
            genres.forEachIndexed { index, (id, name) ->
                launch { resolved.send(index to GenreRail(id, name, matcher.rail(kind, id))) }
            }

            var home = CategoryHome(hero.await(), emptyList())
            var emitted = home.hero.isNotEmpty()
            if (emitted) emit(home)
            val rails = arrayOfNulls<GenreRail>(genres.size)
            repeat(genres.size) {
                val (index, rail) = resolved.receive()
                if (rail.titles.isEmpty()) return@repeat
                rails[index] = rail
                home = home.copy(rails = rails.filterNotNull())
                emitted = true
                emit(home)
            }
            if (!emitted) emit(home)
        }
    }

    /**
     * [categoryHome] from a freshly fetched catalog. If the catalog cannot be fetched the section is
     * empty and the one already indexed stays in use.
     */
    suspend fun refresh(kind: Kind): CategoryHome {
        val fresh = attempt { index(refreshEntries()) }
            ?: return CategoryHome(emptyList(), emptyList())
        matcherLock.withLock { cachedMatcher = fresh }
        return categoryHome(kind)
    }

    suspend fun genrePage(
        kind: Kind,
        genreId: Int,
        page: Int,
    ): Pair<List<PlayableTitle>, Boolean> = listing { source.discover(kind, genreId, page) }

    suspend fun search(kind: Kind, query: String, page: Int): Pair<List<PlayableTitle>, Boolean> {
        if (query.isBlank()) return emptyList<PlayableTitle>() to false
        return listing { source.search(kind, query, page) }
    }

    /** A later page failing keeps what the earlier ones gave. */
    private suspend fun CatalogMatcher.rail(kind: Kind, genreId: Int): List<PlayableTitle> {
        val titles = mutableListOf<TitleSummary>()
        var playable = emptyList<PlayableTitle>()
        for (page in 1..MAX_RAIL_PAGES) {
            val result = attempt { source.discover(kind, genreId, page) } ?: break
            titles += result.titles
            playable = playable(titles)
            if (playable.size >= RAIL_LIMIT || !result.hasMore) break
        }
        return playable.take(RAIL_LIMIT)
    }

    private suspend fun listing(
        fetch: suspend () -> TitlePage,
    ): Pair<List<PlayableTitle>, Boolean> {
        val result = fetch()
        return matcher().playable(result.titles) to result.hasMore
    }

    /**
     * Built once and kept, since reading and indexing the catalog takes seconds on a TV. A failure
     * to read the catalog is thrown and nothing is kept, so the next call tries again.
     */
    private suspend fun matcher(): CatalogMatcher = matcherLock.withLock {
        cachedMatcher ?: index(entriesProvider()).also { cachedMatcher = it }
    }

    // Indexing tens of thousands of entries is too slow for the caller's thread.
    private suspend fun index(entries: List<ProviderEntry>): CatalogMatcher =
        withContext(Dispatchers.Default) { CatalogMatcher(entries) }

    private suspend fun CatalogMatcher.playable(titles: List<TitleSummary>): List<PlayableTitle> =
        withContext(Dispatchers.Default) {
            titles.distinctBy { it.kind to it.tmdbId }.mapNotNull { title ->
                match(title).takeIf { it.isNotEmpty() }?.let { PlayableTitle(title, it) }
            }
        }

    /** Null if [block] failed in any way. Cancellation is not a failure and passes through. */
    private inline fun <T> attempt(block: () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The class only: provider messages and URLs can carry the password.
            Logger.getLogger(ServicesRepository::class.java.name)
                .warning("Browse load failed: ${e::class.simpleName}")
            null
        }
}
