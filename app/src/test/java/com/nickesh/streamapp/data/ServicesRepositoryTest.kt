package com.nickesh.streamapp.data

import java.io.IOException
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MATCHING = 1
private const val UNMATCHED = 2

@OptIn(ExperimentalCoroutinesApi::class)
class ServicesRepositoryTest {

    private fun title(id: Int, kind: Kind = Kind.MOVIE) =
        TitleSummary(id, kind, "T$id", null, null, null, emptyList(), null, null)

    private fun entry(id: Int, kind: Kind = Kind.MOVIE) =
        ProviderEntry(id, kind, "Entry $id", id, null, "mp4", null, null)

    private fun page(ids: Iterable<Int>, page: Int = 1, totalPages: Int = 1) =
        TitlePage(ids.map { title(it) }, page, totalPages)

    private class FakeSource(
        val onTrending: (Kind) -> List<TitleSummary> = { emptyList() },
        val onDiscover: (Int, Int) -> TitlePage = { _, page -> TitlePage(emptyList(), page, 1) },
        val onSearch: (String, Int) -> TitlePage = { _, page -> TitlePage(emptyList(), page, 1) },
    ) : TitleSource {
        val discovered = mutableListOf<Pair<Int, Int>>()
        val searched = mutableListOf<Triple<Kind, String, Int>>()

        override suspend fun trending(kind: Kind) = onTrending(kind)

        override suspend fun discover(kind: Kind, genreId: Int, page: Int): TitlePage {
            discovered += genreId to page
            return onDiscover(genreId, page)
        }

        override suspend fun search(kind: Kind, query: String, page: Int): TitlePage {
            searched += Triple(kind, query, page)
            return onSearch(query, page)
        }
    }

    /** The provider carries every id in [ids] as a movie. */
    private fun repo(
        source: TitleSource,
        ids: Iterable<Int> = listOf(MATCHING),
        rails: List<Pair<Int, String>> = listOf(10 to "Ten"),
    ) = ServicesRepository(source, { ids.map { entry(it) } }, { rails })

    private fun List<PlayableTitle>.ids() = map { it.summary.tmdbId }

    @Test
    fun `category home drops a rail with no playable title and keeps the rest in order`() = runTest {
        val source = FakeSource(
            onDiscover = { genre, page ->
                page(listOf(if (genre == 20) UNMATCHED else MATCHING), page)
            },
        )

        val home = repo(source, rails = listOf(10 to "Ten", 20 to "Twenty", 30 to "Thirty"))
            .categoryHome(Kind.MOVIE)

        assertEquals(listOf(10 to "Ten", 30 to "Thirty"), home.rails.map { it.id to it.name })
        assertEquals(listOf(MATCHING), home.rails.first().titles.ids())
        assertEquals(listOf(entry(MATCHING)), home.rails.first().titles.single().sources)
    }

    @Test
    fun `category home caps the hero at six and a rail at ten`() = runTest {
        val source = FakeSource(
            onTrending = { (1..10).map { title(it) } },
            onDiscover = { _, page -> page(1..30, page, totalPages = 9) },
        )

        val home = repo(source, ids = 1..30).categoryHome(Kind.MOVIE)

        assertEquals((1..6).toList(), home.hero.ids())
        assertEquals((1..10).toList(), home.rails.single().titles.ids())
        assertEquals(listOf(10 to 1), source.discovered)
    }

    @Test
    fun `a thin rail takes a second page and drops repeats`() = runTest {
        val source = FakeSource(
            onDiscover = { _, page ->
                page(if (page == 1) 1..8 else 5..25, page, totalPages = 9)
            },
        )

        val home = repo(source, ids = 1..25).categoryHome(Kind.MOVIE)

        assertEquals((1..10).toList(), home.rails.single().titles.ids())
        assertEquals(listOf(10 to 1, 10 to 2), source.discovered)
    }

    @Test
    fun `a rail stops after two pages or when pages run out`() = runTest {
        val sparse = FakeSource(onDiscover = { _, page -> page(listOf(page), page, totalPages = 9) })
        val short = FakeSource(onDiscover = { _, page -> page(listOf(page), page) })

        val home = repo(sparse, ids = 1..9).categoryHome(Kind.MOVIE)
        repo(short, ids = 1..9).categoryHome(Kind.MOVIE)

        assertEquals(listOf(1, 2), home.rails.single().titles.ids())
        assertEquals(listOf(10 to 1, 10 to 2), sparse.discovered)
        assertEquals(listOf(10 to 1), short.discovered)
    }

    @Test
    fun `a failing call costs only what it was fetching`() = runTest {
        val source = FakeSource(
            onTrending = { throw IOException("no") },
            onDiscover = { genre, page ->
                if (genre == 20 || page == 2) throw IOException("no")
                page(listOf(MATCHING), page, totalPages = 3)
            },
        )

        val home = repo(source, rails = listOf(10 to "Ten", 20 to "Twenty"))
            .categoryHome(Kind.MOVIE)

        assertTrue(home.hero.isEmpty())
        assertEquals(listOf(10), home.rails.map { it.id })
    }

    @Test
    fun `an unreadable catalog gives an empty result and logs only the class`() = runTest {
        val logged = mutableListOf<LogRecord>()
        val handler = object : Handler() {
            override fun publish(record: LogRecord) {
                logged += record
            }
            override fun flush() {}
            override fun close() {}
        }
        val logger = Logger.getLogger(ServicesRepository::class.java.name)
        logger.addHandler(handler)
        try {
            val source = FakeSource(onDiscover = { _, page -> page(listOf(MATCHING), page) })
            val repo = ServicesRepository(source, { throw IOException("http://host/secret") })

            assertEquals(CategoryHome(emptyList(), emptyList()), repo.categoryHome(Kind.MOVIE))
        } finally {
            logger.removeHandler(handler)
        }
        assertTrue(logged.isNotEmpty())
        assertTrue(logged.all { it.thrown == null && "secret" !in it.message })
    }

    @Test
    fun `cancellation passes through`() {
        val source = FakeSource(onTrending = { throw CancellationException() })

        assertThrows(CancellationException::class.java) {
            runBlocking { repo(source).categoryHome(Kind.MOVIE) }
        }
    }

    @Test
    fun `genre page returns playable titles and whether there is more`() = runTest {
        val source = FakeSource(
            onDiscover = { _, page -> page(listOf(MATCHING, UNMATCHED), page, totalPages = 2) },
        )
        val repo = repo(source)

        val (first, more) = repo.genrePage(Kind.MOVIE, 10, 1)
        val (_, moreAfterLast) = repo.genrePage(Kind.MOVIE, 10, 2)

        assertEquals(listOf(MATCHING), first.ids())
        assertTrue(more)
        assertEquals(false, moreAfterLast)
        assertEquals(listOf(10 to 1, 10 to 2), source.discovered)
    }

    @Test
    fun `search returns playable titles and whether there is more`() = runTest {
        val source = FakeSource(
            onSearch = { _, page -> page(listOf(UNMATCHED, MATCHING), page, totalPages = 4) },
        )

        val (titles, more) = repo(source).search(Kind.MOVIE, "con", 3)

        assertEquals(listOf(MATCHING), titles.ids())
        assertTrue(more)
        assertEquals(listOf(Triple(Kind.MOVIE, "con", 3)), source.searched)
    }

    @Test
    fun `a blank query asks nothing`() = runTest {
        val source = FakeSource()
        val repo = repo(source)

        assertEquals(emptyList<PlayableTitle>() to false, repo.search(Kind.MOVIE, "", 1))
        assertEquals(emptyList<PlayableTitle>() to false, repo.search(Kind.MOVIE, "  \n ", 1))
        assertTrue(source.searched.isEmpty())
    }

    @Test
    fun `series titles match the provider's series only`() = runTest {
        val source = FakeSource(
            onTrending = { kind -> listOf(title(1, kind), title(2, kind)) },
            onSearch = { _, page -> TitlePage(listOf(title(1, Kind.SERIES)), page, 1) },
        )
        val repo = ServicesRepository(
            source,
            { listOf(entry(1, Kind.SERIES), entry(2, Kind.MOVIE)) },
            { emptyList() },
        )

        val hero = repo.categoryHome(Kind.SERIES).hero
        val (found, _) = repo.search(Kind.SERIES, "t", 1)

        assertEquals(listOf(1), hero.ids())
        assertEquals(listOf(entry(1, Kind.SERIES)), hero.single().sources)
        assertEquals(listOf(1), found.ids())
    }

    @Test
    fun `the catalog is read once however many calls need it`() = runTest {
        var reads = 0
        val source = FakeSource(onDiscover = { _, page -> page(listOf(MATCHING), page) })
        val repo = ServicesRepository(
            source,
            {
                reads++
                delay(100)
                listOf(entry(MATCHING))
            },
            { listOf(10 to "Ten") },
        )

        listOf(
            async { repo.categoryHome(Kind.MOVIE) },
            async { repo.genrePage(Kind.MOVIE, 10, 1) },
            async { repo.search(Kind.MOVIE, "a", 1) },
        ).awaitAll()
        repo.genrePage(Kind.MOVIE, 10, 2)
        repo.search(Kind.MOVIE, "b", 1)

        assertEquals(1, reads)
    }

    @Test
    fun `a failed catalog read is tried again`() = runTest {
        var reads = 0
        val source = FakeSource(onDiscover = { _, page -> page(listOf(MATCHING), page) })
        val repo = ServicesRepository(
            source,
            { if (++reads == 1) throw IOException("no") else listOf(entry(MATCHING)) },
        )

        assertThrowsIo { repo.genrePage(Kind.MOVIE, 10, 1) }
        val (second, _) = repo.genrePage(Kind.MOVIE, 10, 1)

        assertEquals(listOf(MATCHING), second.ids())
    }

    @Test
    fun `rails load together and keep their order`() = runTest {
        val source = object : TitleSource {
            override suspend fun trending(kind: Kind) = emptyList<TitleSummary>()
            override suspend fun discover(kind: Kind, genreId: Int, page: Int): TitlePage {
                delay(genreId.toLong())
                return page(listOf(MATCHING), page)
            }
            override suspend fun search(kind: Kind, query: String, page: Int) = page(emptyList())
        }

        val home = repo(source, rails = listOf(300 to "Slow", 100 to "Fast"))
            .categoryHome(Kind.MOVIE)

        assertEquals(listOf(300, 100), home.rails.map { it.id })
        assertEquals(300L, currentTime)
    }

    @Test
    fun `a failed listing is thrown rather than passed off as the end`() = runTest {
        val source = FakeSource(
            onDiscover = { _, _ -> throw IOException("no") },
            onSearch = { _, _ -> throw IOException("no") },
        )
        val repo = repo(source)

        assertThrowsIo { repo.genrePage(Kind.MOVIE, 10, 1) }
        assertThrowsIo { repo.search(Kind.MOVIE, "a", 1) }
    }

    @Test
    fun `a listing without a catalog is thrown`() = runTest {
        val repo = ServicesRepository(FakeSource(), { throw IOException("no") })

        assertThrowsIo { repo.genrePage(Kind.MOVIE, 10, 1) }
        assertThrowsIo { repo.search(Kind.MOVIE, "a", 1) }
    }

    private suspend fun assertThrowsIo(block: suspend () -> Unit) {
        val thrown = runCatching { block() }.exceptionOrNull()
        assertTrue("threw $thrown", thrown is IOException)
    }

    /** Each rail waits for its own gate, so a test chooses the order they resolve in. */
    private inner class GatedSource(genres: List<Int>) : TitleSource {
        val gates = genres.associateWith { CompletableDeferred<List<Int>>() }

        override suspend fun trending(kind: Kind) = listOf(title(MATCHING))

        override suspend fun discover(kind: Kind, genreId: Int, page: Int) =
            page(gates.getValue(genreId).await(), page)

        override suspend fun search(kind: Kind, query: String, page: Int) = page(emptyList())
    }

    private val threeRails = listOf(10 to "Ten", 20 to "Twenty", 30 to "Thirty")

    private fun CategoryHome.railIds() = rails.map { it.id }

    @Test
    fun `the stream gives the hero first then a rail at a time in screen order`() = runTest {
        val source = GatedSource(listOf(10, 20, 30))
        val emissions = repo(source, rails = threeRails)
            .categoryHomeStream(Kind.MOVIE)
            .produceIn(this)

        val first = emissions.receive()
        assertEquals(listOf(MATCHING), first.hero.ids())
        assertTrue(first.rails.isEmpty())

        source.gates.getValue(30).complete(listOf(MATCHING))
        assertEquals(listOf(30), emissions.receive().railIds())

        source.gates.getValue(10).complete(listOf(MATCHING))
        val second = emissions.receive()
        assertEquals(listOf(10, 30), second.railIds())
        assertEquals(first.hero, second.hero)

        source.gates.getValue(20).complete(listOf(MATCHING))
        assertEquals(listOf(10, 20, 30), emissions.receive().railIds())
        assertTrue(emissions.receiveCatching().isClosed)
    }

    @Test
    fun `the stream holds a rail that beats the hero until the hero is out`() = runTest {
        val source = object : TitleSource {
            val trendingGate = CompletableDeferred<Unit>()
            override suspend fun trending(kind: Kind): List<TitleSummary> {
                trendingGate.await()
                return listOf(title(MATCHING))
            }
            override suspend fun discover(kind: Kind, genreId: Int, page: Int): TitlePage {
                trendingGate.complete(Unit)
                return page(listOf(MATCHING), page)
            }
            override suspend fun search(kind: Kind, query: String, page: Int) = page(emptyList())
        }

        val emissions = repo(source).categoryHomeStream(Kind.MOVIE).toList()

        assertEquals(listOf(emptyList<Int>(), listOf(10)), emissions.map { it.railIds() })
        assertEquals(listOf(MATCHING), emissions.first().hero.ids())
    }

    @Test
    fun `the stream leaves out empty and failed rails without a repeat emission`() = runTest {
        val source = GatedSource(listOf(10, 20, 30))
        source.gates.getValue(10).complete(listOf(UNMATCHED))
        source.gates.getValue(20).completeExceptionally(IOException("no"))
        source.gates.getValue(30).complete(listOf(MATCHING))

        val emissions = repo(source, rails = threeRails).categoryHomeStream(Kind.MOVIE).toList()

        assertEquals(listOf(emptyList<Int>(), listOf(30)), emissions.map { it.railIds() })
    }

    @Test
    fun `the stream with nothing to show gives one empty section`() = runTest {
        val empty = CategoryHome(emptyList(), emptyList())
        val noCatalog = ServicesRepository(FakeSource(), { throw IOException("no") })

        assertEquals(listOf(empty), noCatalog.categoryHomeStream(Kind.MOVIE).toList())
        assertEquals(listOf(empty), repo(FakeSource()).categoryHomeStream(Kind.MOVIE).toList())
    }

    @Test
    fun `refresh rebuilds the section and the matcher from a fresh catalog`() = runTest {
        var reads = 0
        var trendings = 0
        val source = FakeSource(
            onTrending = {
                trendings++
                listOf(title(1), title(2))
            },
            onDiscover = { _, page -> page(listOf(1, 2), page) },
        )
        val repo = ServicesRepository(
            source,
            { reads++; listOf(entry(1)) },
            { listOf(10 to "Ten") },
            refreshEntries = { listOf(entry(2)) },
        )
        repo.categoryHome(Kind.MOVIE)

        val refreshed = repo.refresh(Kind.MOVIE)
        val (later, _) = repo.genrePage(Kind.MOVIE, 10, 1)

        assertEquals(listOf(2), refreshed.hero.ids())
        assertEquals(listOf(2), refreshed.rails.single().titles.ids())
        assertEquals(listOf(2), later.ids())
        assertEquals(2, trendings)
        assertEquals(1, reads)
    }

    @Test
    fun `a failed refresh gives an empty section and keeps the old matcher`() = runTest {
        val source = FakeSource(onDiscover = { _, page -> page(listOf(MATCHING), page) })
        val repo = ServicesRepository(
            source,
            { listOf(entry(MATCHING)) },
            { listOf(10 to "Ten") },
            refreshEntries = { throw IOException("no") },
        )
        repo.categoryHome(Kind.MOVIE)

        assertEquals(CategoryHome(emptyList(), emptyList()), repo.refresh(Kind.MOVIE))
        assertEquals(listOf(MATCHING), repo.genrePage(Kind.MOVIE, 10, 1).first.ids())
    }

    @Test
    fun `default rails are listed per kind in order`() {
        assertEquals(
            listOf(28, 35, 27, 878, 53, 18, 12, 16, 10751, 10749),
            defaultRails(Kind.MOVIE).map { it.first },
        )
        assertEquals(
            listOf(10759, 35, 18, 10765, 80, 9648, 16, 10762, 10764, 99),
            defaultRails(Kind.SERIES).map { it.first },
        )
        assertEquals("Science Fiction", defaultRails(Kind.MOVIE)[3].second)
        assertEquals("Sci-Fi & Fantasy", defaultRails(Kind.SERIES)[3].second)
    }
}
