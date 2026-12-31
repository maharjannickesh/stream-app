package com.nickesh.streamapp.data

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ResumeStoreTest {
    private val cacheDir = Files.createTempDirectory("resume").toFile()
    private val store = ResumeStore(cacheDir)
    private val file = File(cacheDir, "resume.json")

    @After
    fun tearDown() {
        cacheDir.deleteRecursively()
    }

    private fun item(
        id: Int,
        positionMs: Long = 500,
        updatedAt: Long = id.toLong(),
        posterUrl: String? = "https://image.tmdb.org/t/p/w500/p$id.jpg",
    ) = ResumeItem(
        key = "movie-$id",
        kind = ResumeKind.MOVIE,
        tmdbId = id,
        title = "T$id",
        posterUrl = posterUrl,
        backdropUrl = "https://image.tmdb.org/t/p/w1280/b$id.jpg",
        subLabel = null,
        streamId = id * 10,
        container = "mkv",
        positionMs = positionMs,
        durationMs = 1_000,
        updatedAt = updatedAt,
    )

    @Test
    fun upsertedItemIsInProgress() {
        store.upsert(item(1))

        assertEquals(listOf(item(1)), store.inProgress())
    }

    @Test
    fun sameKeyIsReplaced() {
        store.upsert(item(1))
        val later = item(1, positionMs = 700, updatedAt = 2)
            .copy(subLabel = "S1 · E3", season = 1, episode = 3)
        store.upsert(later)

        assertEquals(listOf(later), store.inProgress())
    }

    @Test
    fun finishedItemRemovesTheEntry() {
        store.upsert(item(1))
        store.upsert(item(1, positionMs = 950))
        store.upsert(item(2, positionMs = 1_000))

        assertEquals(emptyList<ResumeItem>(), store.inProgress())
        assertFalse(file.readText().contains("movie-"))
    }

    @Test
    fun removeDropsTheEntry() {
        store.upsert(item(1))
        store.upsert(item(2))
        store.remove("movie-1")

        assertEquals(listOf(item(2)), store.inProgress())
    }

    @Test
    fun barelyStartedItemsAreLeftOut() {
        store.upsert(item(1, positionMs = 29))
        store.upsert(item(2, positionMs = 30))
        store.upsert(item(3, positionMs = 500).copy(durationMs = 0))

        assertEquals(listOf(item(2, positionMs = 30)), store.inProgress())
    }

    @Test
    fun queuedItemIsInProgressBeforeItHasStarted() {
        val queued = item(2, positionMs = 0).copy(durationMs = 0, queued = true)
        store.upsert(item(1))
        store.upsert(queued)
        store.upsert(item(3))

        assertEquals(listOf(item(3), queued, item(1)), store.inProgress())
    }

    @Test
    fun finishedItemIsLeftOutEvenWhenQueued() {
        store.upsert(item(1, positionMs = 950).copy(queued = true))

        assertEquals(emptyList<ResumeItem>(), store.inProgress())
    }

    @Test
    fun tenMostRecentAreReturnedNewestFirst() {
        // Inserted out of order so insertion order cannot pass for recency.
        listOf(5, 12, 1, 9, 3, 11, 7, 2, 10, 4, 8, 6).forEach { store.upsert(item(it)) }

        assertEquals((12 downTo 3).toList(), store.inProgress().map { it.tmdbId })
    }

    @Test
    fun itemsSurviveANewStore() {
        store.upsert(item(1))
        store.upsert(item(2, posterUrl = null))

        assertEquals(listOf(item(2, posterUrl = null), item(1)), ResumeStore(cacheDir).inProgress())
    }

    @Test
    fun queuedItemSurvivesANewStore() {
        val queued = item(2, positionMs = 0).copy(durationMs = 0, queued = true)
        store.upsert(item(1))
        store.upsert(queued)

        assertEquals(listOf(queued, item(1)), ResumeStore(cacheDir).inProgress())
    }

    @Test
    fun fileHoldsNoUrlOrPassword() {
        store.upsert(item(1))
        val stream = "http://host:8080/movie/user/password/2.mkv"
        store.upsert(item(2, posterUrl = stream).copy(backdropUrl = stream))

        val text = file.readText()
        assertFalse(text, text.contains("http"))
        assertFalse(text, text.contains("://"))
        assertFalse(text, text.contains("password"))
        // An address that is not a TMDB image is not kept at all.
        val reread = ResumeStore(cacheDir).inProgress().first()
        assertNull(reread.posterUrl)
        assertNull(reread.backdropUrl)
    }

    @Test
    fun onlyTheNewestFiftyAreKeptOnDisk() {
        (1..60).forEach { store.upsert(item(it)) }

        assertNull(store.find("movie-10"))
        assertEquals(item(11), store.find("movie-11"))
        assertEquals(item(60), store.find("movie-60"))
    }

    @Test
    fun missingOrCorruptFileIsEmpty() {
        assertEquals(emptyList<ResumeItem>(), store.inProgress())

        file.writeText("{not json")
        assertEquals(emptyList<ResumeItem>(), store.inProgress())

        store.upsert(item(1))
        assertEquals(listOf(item(1)), store.inProgress())
    }
}
