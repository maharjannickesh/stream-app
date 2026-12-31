package com.nickesh.streamapp.data

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchlistStoreTest {
    private val cacheDir = Files.createTempDirectory("watchlist").toFile()
    private val store = WatchlistStore(cacheDir)
    private val file = File(cacheDir, "watchlist.json")

    @After
    fun tearDown() {
        cacheDir.deleteRecursively()
    }

    private fun title(id: Int, kind: Kind = Kind.MOVIE) = TitleSummary(
        tmdbId = id,
        kind = kind,
        title = "T$id",
        year = "2024",
        overview = "About $id",
        rating = 7.5,
        genres = listOf("Drama"),
        posterUrl = "https://image.tmdb.org/t/p/w500/p$id.jpg",
        backdropUrl = null,
    )

    @Test
    fun toggleAddsThenRemoves() {
        store.toggle(title(1))
        assertEquals(listOf(title(1)), store.all())

        // Matched by kind and tmdbId, even if the metadata has changed since.
        store.toggle(title(1).copy(title = "Renamed", rating = null))
        assertEquals(emptyList<TitleSummary>(), store.all())
    }

    @Test
    fun hasReflectsState() {
        assertFalse(store.has(Kind.MOVIE, 1))
        store.toggle(title(1))
        assertTrue(store.has(Kind.MOVIE, 1))
        assertFalse(store.has(Kind.MOVIE, 2))
        store.toggle(title(1))
        assertFalse(store.has(Kind.MOVIE, 1))
    }

    @Test
    fun movieAndSeriesWithOneIdAreSeparate() {
        store.toggle(title(1, Kind.MOVIE))
        assertFalse(store.has(Kind.SERIES, 1))
        store.toggle(title(1, Kind.SERIES))
        store.toggle(title(1, Kind.MOVIE))

        assertEquals(listOf(title(1, Kind.SERIES)), store.all())
    }

    @Test
    fun mostRecentlyAddedIsFirst() {
        store.toggle(title(1))
        store.toggle(title(2, Kind.SERIES))
        store.toggle(title(3))
        assertEquals(listOf(title(3), title(2, Kind.SERIES), title(1)), store.all())

        // Removed and added again, it goes back to the front.
        store.toggle(title(1))
        store.toggle(title(1))
        assertEquals(listOf(title(1), title(3), title(2, Kind.SERIES)), store.all())
    }

    @Test
    fun watchlistSurvivesANewStore() {
        val bare = title(1).copy(year = null, overview = null, rating = null, posterUrl = null)
        store.toggle(bare)
        store.toggle(title(2, Kind.SERIES))

        assertEquals(listOf(title(2, Kind.SERIES), bare), WatchlistStore(cacheDir).all())
    }

    @Test
    fun missingOrCorruptFileIsEmpty() {
        assertEquals(emptyList<TitleSummary>(), store.all())

        file.writeText("{not json")
        assertEquals(emptyList<TitleSummary>(), store.all())
        assertFalse(store.has(Kind.MOVIE, 1))

        store.toggle(title(1))
        assertEquals(listOf(title(1)), store.all())
    }

    @Test
    fun clearForgetsEverything() {
        store.clear()
        store.toggle(title(1))

        store.clear()

        assertFalse(file.exists())
        assertEquals(emptyList<TitleSummary>(), store.all())
    }
}
