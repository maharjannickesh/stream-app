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

    private suspend fun SubtitleCache.uri(
        key: String,
        subtitle: Subtitle,
        season: Int? = null,
        episode: Int? = null,
    ) = localUri(key, subtitle, season, episode)

    private fun fileAt(uri: String) = File(URI(uri).path)

    private fun cachedFiles() = folder.root.walk().filter { it.isFile }.toList()

    @Test
    fun aMissDownloadsAndAHitDoesNot() = runBlocking {
        val cache = cache()

        val first = cache.uri("movie-1", sub())
        val second = cache.uri("movie-1", sub())

        assertTrue(first.startsWith("file://"))
        assertEquals(first, second)
        assertEquals("WEBVTT https://subs.example/en", fileAt(first).readText())
        assertEquals(1, calls)
    }

    @Test
    fun aHitOutlivesTheInstance() = runBlocking {
        cache().uri("movie-1", sub())
        cache().uri("movie-1", sub())

        assertEquals(1, calls)
    }

    @Test
    fun episodesOfOneSeriesDoNotShareASubtitle() = runBlocking {
        val cache = cache()

        val one = cache.uri("series-1", sub(), season = 1, episode = 1)
        val two = cache.uri("series-1", sub(), season = 1, episode = 2)
        val three = cache.uri("series-1", sub(), season = 2, episode = 1)

        assertEquals(3, setOf(one, two, three).size)
        assertEquals(3, calls)
    }

    @Test
    fun aNewAddressForTheSameSubtitleStillHits() = runBlocking {
        val cache = cache()

        val first = cache.uri("movie-1", sub(url = "https://subs.example/a?sig=1"))
        val second = cache.uri("movie-1", sub(url = "https://subs.example/b?sig=2"))

        assertEquals(first, second)
        assertEquals(1, calls)
    }

    @Test
    fun anotherDisplayNameIsAnotherSubtitle() = runBlocking {
        val cache = cache()

        cache.uri("movie-1", sub())
        cache.uri("movie-1", sub().copy(display = "English (SDH)"))

        assertEquals(2, calls)
    }

    @Test
    fun anOverAgeFileIsFetchedAgain() = runBlocking {
        val cache = cache(ttlMs = 60_000)
        val file = fileAt(cache.uri("movie-1", sub()))
        assertTrue(file.setLastModified(System.currentTimeMillis() - 120_000))

        assertEquals(file, fileAt(cache.uri("movie-1", sub())))
        assertEquals(2, calls)
        cache.uri("movie-1", sub())
        assertEquals(2, calls)
    }

    @Test
    fun anOverAgeFileThatCannotBeFetchedIsNotUsed() = runBlocking {
        val file = fileAt(cache().uri("movie-1", sub()))
        assertTrue(file.setLastModified(System.currentTimeMillis() - 120_000))

        val offline = SubtitleCache(folder.root, fetch = { null }, ttlMs = 60_000)

        assertEquals(sub().url, offline.uri("movie-1", sub()))
    }

    @Test
    fun anErrorPageIsNotCached() = runBlocking {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        for (body in listOf(
            "<!DOCTYPE html>".toByteArray(),
            " \r\n\t<?xml version=\"1.0\"?><Error/>".toByteArray(),
            bom + "\n<html>".toByteArray(),
            "  \n".toByteArray(),
        )) {
            assertEquals(sub().url, SubtitleCache(folder.root, { body }).uri("movie-1", sub()))
        }
        assertEquals(emptyList<File>(), cachedFiles())
    }

    @Test
    fun aSubtitleWithAByteOrderMarkOrTagsInsideIsCached() = runBlocking {
        val body = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            "1\n00:00:01,000 --> 00:00:02,000\n<i>Hi</i>".toByteArray()

        val uri = SubtitleCache(folder.root, { body }).uri("movie-1", sub())

        assertTrue(uri.startsWith("file://"))
    }

    @Test
    fun aFailedFetchFallsBackToTheRemoteUrl() = runBlocking {
        val remote = sub()
        for (fetch in listOf<suspend (String) -> ByteArray?>(
            { null },
            { ByteArray(0) },
            { throw IOException() },
        )) {
            assertEquals(remote.url, SubtitleCache(folder.root, fetch).uri("movie-1", remote))
        }
        assertEquals(emptyList<File>(), cachedFiles())
    }

    @Test(expected = CancellationException::class)
    fun cancellationIsNotSwallowed() {
        runBlocking {
            SubtitleCache(folder.root, fetch = { throw CancellationException() })
                .uri("movie-1", sub())
        }
    }

    @Test
    fun aDiskErrorFallsBackToTheRemoteUrl() = runBlocking {
        // A file where the directory should go.
        val root = folder.newFile("subs")

        assertEquals(sub().url, cache(root).uri("movie-1", sub()))
    }

    @Test
    fun purgeRemovesOnlyThatTitle() = runBlocking {
        val cache = cache()
        cache.uri("movie-1", sub("en"))
        cache.uri("movie-1", sub("fr"))
        cache.uri("movie-2", sub("en"))

        cache.purge("movie-1")

        assertEquals(1, cachedFiles().size)
        cache.uri("movie-2", sub("en"))
        assertEquals(3, calls)
        cache.uri("movie-1", sub("en"))
        assertEquals(4, calls)
    }

    @Test
    fun sweepRemovesOnlyWhatIsOlderThanTheTtl() = runBlocking {
        val cache = cache(ttlMs = 60_000)
        val old = fileAt(cache.uri("movie-1", sub()))
        val fresh = fileAt(cache.uri("movie-2", sub()))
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
        cache().uri("movie-1", sub())

        val path = cachedFiles().single().relativeTo(folder.root).path
        assertTrue(path.matches(Regex("[0-9a-f]{64}/[0-9a-f]{64}\\.sub")))
    }
}
