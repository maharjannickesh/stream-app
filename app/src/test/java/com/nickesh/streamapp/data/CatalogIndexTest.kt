package com.nickesh.streamapp.data

import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogIndexTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun snapshot() = File(tmp.root, "provider_catalog.json.index")

    private fun snapshotting(file: File, stamp: Long, entries: suspend () -> List<ProviderEntry>) =
        CatalogIndex(entries, snapshotFile = file, stamp = { stamp }, appVersion = 5)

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

    @Test
    fun `loads from the snapshot without reading entries`() = runTest {
        val file = snapshot()
        val saved = CatalogMatcher(listOf(entry(1)))
        assertTrue(CatalogSnapshot.write(file, saved, 100, 5))

        val loaded = snapshotting(file, 100) { error("entries must not be read") }.matcher()

        assertEquals(saved.match(title(1)), loaded.match(title(1)))
        assertEquals(listOf(1), loaded.match(title(1)).map { it.id })
    }

    @Test
    fun `builds and writes a snapshot when there is none`() = runTest {
        val file = snapshot()

        snapshotting(file, 100) { listOf(entry(1)) }.matcher()
        assertTrue(file.exists())
        val second = snapshotting(file, 100) { error("entries must not be read") }.matcher()

        assertEquals(listOf(1), second.match(title(1)).map { it.id })
    }

    @Test
    fun `rebuilds and overwrites the snapshot when the stamp changed`() = runTest {
        val file = snapshot()
        assertTrue(CatalogSnapshot.write(file, CatalogMatcher(listOf(entry(1))), 100, 5))
        var reads = 0

        val matcher = snapshotting(file, 101) { reads++; listOf(entry(2)) }.matcher()

        assertEquals(1, reads)
        assertEquals(listOf(2), matcher.match(title(2)).map { it.id })
        assertNotNull(CatalogSnapshot.read(file, 101, 5))
        assertNull(CatalogSnapshot.read(file, 100, 5))
    }

    @Test
    fun `the stamp is read after the entries, which may have just fetched them`() = runTest {
        val file = snapshot()
        var fetchedAt: Long? = null
        val index = CatalogIndex(
            entries = { fetchedAt = 100; listOf(entry(1)) },
            snapshotFile = file,
            stamp = { fetchedAt },
            appVersion = 5,
        )

        index.matcher()

        assertNotNull(CatalogSnapshot.read(file, 100, 5))
    }

    @Test
    fun `no snapshot is saved when the catalog changed during the build`() = runTest {
        val file = snapshot()
        var fetchedAt = 100L
        val index = CatalogIndex(
            entries = { fetchedAt = 101; listOf(entry(1)) },
            snapshotFile = file,
            stamp = { fetchedAt },
            appVersion = 5,
        )

        index.matcher()

        assertFalse(file.exists())
    }

    @Test
    fun `a built matcher is handed out while its snapshot is still being saved`() = runTest {
        val saving = CompletableDeferred<Unit>()
        var built = false
        // Holds the save open at the stamp it reads after the build.
        val index = CatalogIndex(
            entries = { built = true; listOf(entry(1)) },
            snapshotFile = snapshot(),
            stamp = { if (built) saving.await(); 100L },
            appVersion = 5,
        )
        val first = async { index.matcher() }
        runCurrent()
        // The build runs on a real dispatcher and resumes on this one, so both need a turn.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!index.isReady() && System.nanoTime() < deadline) {
            Thread.sleep(1)
            runCurrent()
        }
        assertTrue("not kept before the save", index.isReady())

        val second = async { index.matcher() }
        runCurrent()

        assertTrue("held up by the save", second.isCompleted)
        assertFalse(first.isCompleted)
        saving.complete(Unit)
        assertSame(first.await(), second.await())
    }

    @Test
    fun `rebuild writes a snapshot of the new entries`() = runTest {
        val file = snapshot()

        snapshotting(file, 100) { listOf(entry(1)) }.rebuild(listOf(entry(2)))
        val loaded = snapshotting(file, 100) { error("entries must not be read") }.matcher()

        assertEquals(listOf(2), loaded.match(title(2)).map { it.id })
    }

    @Test
    fun `without a snapshot file the matcher is built from the entries`() = runTest {
        var reads = 0
        val index = CatalogIndex(
            entries = { reads++; listOf(entry(1)) },
            stamp = { error("no stamp is needed") },
        )

        assertEquals(listOf(1), index.matcher().match(title(1)).map { it.id })
        assertEquals(1, reads)
        assertTrue(tmp.root.list().orEmpty().isEmpty())
    }

    @Test
    fun `is ready once a matcher is kept`() = runTest {
        val index = CatalogIndex { listOf(entry(1)) }
        assertFalse(index.isReady())

        index.matcher()

        assertTrue(index.isReady())
    }

    @Test
    fun `clearing the catalog deletes the index snapshot`() {
        val file = snapshot()
        file.writeText("x")

        ProviderCatalog.clear(tmp.root)

        assertFalse(file.exists())
    }
}
