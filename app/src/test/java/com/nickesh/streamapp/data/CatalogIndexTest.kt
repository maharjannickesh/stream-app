package com.nickesh.streamapp.data

import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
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
}
