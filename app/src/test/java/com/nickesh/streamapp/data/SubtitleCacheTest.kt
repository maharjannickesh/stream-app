package com.nickesh.streamapp.data

import java.io.File
import java.io.IOException
import java.net.URI
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SubtitleCacheTest {
    @get:Rule val folder = TemporaryFolder()

    private var calls = 0

    private fun cache(root: File = folder.root, ttlMs: Long = 60_000) =
        SubtitleCache(root, fetch = { url -> calls++; "WEBVTT $url".toByteArray() }, ttlMs = ttlMs)

    private fun sub(
        lang: String = "en",
        url: String = "https://subs.example/$lang",
        format: String = "vtt",
    ) = Subtitle(url, lang, lang, format)

    private fun fileAt(uri: String) = File(URI(uri).path)

    private fun cachedFiles() = folder.root.walk().filter { it.isFile }.toList()

    @Test
    fun aMissDownloadsAndAHitDoesNot() = runBlocking {
        val cache = cache()

        val first = cache.localUri("movie-1", sub())
        val second = cache.localUri("movie-1", sub())

        assertTrue(first.startsWith("file://"))
        assertEquals(first, second)
        assertEquals("WEBVTT https://subs.example/en", fileAt(first).readText())
        assertEquals(1, calls)
    }

    @Test
    fun aHitOutlivesTheInstance() = runBlocking {
        cache().localUri("movie-1", sub())
        cache().localUri("movie-1", sub())

        assertEquals(1, calls)
    }

    @Test
    fun episodesOfOneSeriesDoNotShareASubtitle() = runBlocking {
        val cache = cache()

        val one = cache.localUri("series-1", sub(url = "https://subs.example/e1"))
        val two = cache.localUri("series-1", sub(url = "https://subs.example/e2"))

        assertEquals("WEBVTT https://subs.example/e2", fileAt(two).readText())
        assertFalse(one == two)
    }

    @Test
    fun aFailedFetchFallsBackToTheRemoteUrl() = runBlocking {
        val remote = sub()
        for (fetch in listOf<suspend (String) -> ByteArray?>(
            { null },
            { ByteArray(0) },
            { throw IOException() },
        )) {
            assertEquals(remote.url, SubtitleCache(folder.root, fetch).localUri("movie-1", remote))
        }
        assertEquals(emptyList<File>(), cachedFiles())
    }

    @Test(expected = CancellationException::class)
    fun cancellationIsNotSwallowed() {
        runBlocking {
            SubtitleCache(folder.root, fetch = { throw CancellationException() })
                .localUri("movie-1", sub())
        }
    }

    @Test
    fun aDiskErrorFallsBackToTheRemoteUrl() = runBlocking {
        // A file where the directory should go.
        val root = folder.newFile("subs")

        assertEquals(sub().url, cache(root).localUri("movie-1", sub()))
    }

    @Test
    fun purgeRemovesOnlyThatTitle() = runBlocking {
        val cache = cache()
        cache.localUri("movie-1", sub("en"))
        cache.localUri("movie-1", sub("fr"))
        cache.localUri("movie-2", sub("en"))

        cache.purge("movie-1")

        assertEquals(1, cachedFiles().size)
        cache.localUri("movie-2", sub("en"))
        assertEquals(3, calls)
        cache.localUri("movie-1", sub("en"))
        assertEquals(4, calls)
    }

    @Test
    fun sweepRemovesOnlyWhatIsOlderThanTheTtl() = runBlocking {
        val cache = cache(ttlMs = 60_000)
        val old = fileAt(cache.localUri("movie-1", sub()))
        val fresh = fileAt(cache.localUri("movie-2", sub()))
        assertTrue(old.setLastModified(System.currentTimeMillis() - 120_000))

        cache.sweep()

        assertFalse(old.exists())
        assertFalse(old.parentFile!!.exists())
        assertTrue(fresh.exists())
    }

    @Test
    fun sweepAndPurgeOfNothingAreHarmless() {
        val cache = cache(File(folder.root, "absent"))
        cache.sweep()
        cache.purge("movie-1")
    }

    @Test
    fun namesOnDiskSayNothingAboutWhatWasAsked() = runBlocking {
        cache().localUri("movie-1", sub())

        val path = cachedFiles().single().relativeTo(folder.root).path
        assertTrue(path.matches(Regex("[0-9a-f]{64}/[0-9a-f]{64}\\.sub")))
    }
}
