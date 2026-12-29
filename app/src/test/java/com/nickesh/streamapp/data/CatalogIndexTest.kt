package com.nickesh.streamapp.data

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogIndexTest {

    private fun entry(id: Int) =
        ProviderEntry(id, Kind.MOVIE, "Entry $id", id, null, "mp4", null, null)

    private fun title(id: Int) =
        TitleSummary(id, Kind.MOVIE, "T$id", null, null, null, emptyList(), null, null)

    private fun source() = object : TitleSource {
        override suspend fun trending(kind: Kind) = emptyList<TitleSummary>()
        override suspend fun discover(kind: Kind, genreId: Int, page: Int) =
            TitlePage(emptyList(), page, 1)
        override suspend fun search(kind: Kind, query: String, page: Int) =
            TitlePage(emptyList(), page, 1)
    }

    @Test
    fun `indexes once and reuses the same matcher across calls`() = runTest {
        var reads = 0
        val index = CatalogIndex { reads++; listOf(entry(1)) }

        val first = index.matcher()
        val second = index.matcher()

        assertEquals(1, reads)
        assertSame(first, second)
    }

    @Test
    fun `concurrent callers index the catalog only once`() = runTest {
        var reads = 0
        val index = CatalogIndex { reads++; delay(100); listOf(entry(1)) }

        val matchers = listOf(
            async { index.matcher() },
            async { index.matcher() },
            async { index.matcher() },
        ).awaitAll()

        assertEquals(1, reads)
        assertTrue(matchers.all { it === matchers.first() })
    }

    @Test
    fun `a failed read is thrown and the next call tries again`() = runTest {
        var reads = 0
        val index = CatalogIndex {
            if (++reads == 1) throw IOException("no") else listOf(entry(1))
        }

        val thrown = runCatching { index.matcher() }.exceptionOrNull()
        val built = index.matcher()

        assertTrue("threw $thrown", thrown is IOException)
        assertEquals(2, reads)
        assertEquals(listOf(1), built.match(title(1)).map { it.id })
    }

    @Test
    fun `repositories sharing one index build the catalog once between them`() = runTest {
        var reads = 0
        val index = CatalogIndex { reads++; listOf(entry(1)) }
        val movies = ServicesRepository(source(), index) { listOf(10 to "Ten") }
        val series = ServicesRepository(source(), index) { listOf(10 to "Ten") }

        movies.categoryHome(Kind.MOVIE)
        series.categoryHome(Kind.SERIES)

        assertEquals(1, reads)
    }

    @Test
    fun `rebuild swaps in a matcher for the new entries`() = runTest {
        val index = CatalogIndex { listOf(entry(1)) }
        index.matcher()

        index.rebuild(listOf(entry(2)))
        val matcher = index.matcher()

        assertEquals(listOf(2), matcher.match(title(2)).map { it.id })
        assertTrue(matcher.match(title(1)).isEmpty())
    }

    @Test
    fun `rebuild without a prior build still yields the new matcher`() = runTest {
        var reads = 0
        val index = CatalogIndex { reads++; listOf(entry(1)) }

        index.rebuild(listOf(entry(2)))
        val matcher = index.matcher()

        assertEquals(0, reads)
        assertEquals(listOf(2), matcher.match(title(2)).map { it.id })
    }

    @Test
    fun `a matcher asked for during a rebuild is the old one, not held up or partial`() = runTest {
        val index = CatalogIndex { listOf(entry(1)) }
        val old = index.matcher()
        val building = CountDownLatch(1)
        val release = CountDownLatch(1)
        // Holds the build open part way through reading the new entries.
        val slow = object : AbstractList<ProviderEntry>() {
            override val size = 1
            override fun get(index: Int): ProviderEntry {
                building.countDown()
                release.await(5, TimeUnit.SECONDS)
                return entry(2)
            }
        }

        val rebuild = launch { index.rebuild(slow) }
        runCurrent()
        assertTrue("build never started", building.await(5, TimeUnit.SECONDS))
        val during = index.matcher()
        release.countDown()
        rebuild.join()

        assertSame(old, during)
        assertEquals(listOf(1), during.match(title(1)).map { it.id })
        assertEquals(listOf(2), index.matcher().match(title(2)).map { it.id })
    }
}
