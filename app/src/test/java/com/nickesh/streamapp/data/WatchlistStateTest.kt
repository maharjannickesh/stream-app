package com.nickesh.streamapp.data

import java.nio.file.Files
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WatchlistStateTest {
    private val dir = Files.createTempDirectory("watchlist").toFile()
    private val store = WatchlistStore(dir)

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun title(id: Int) = TitleSummary(
        tmdbId = id,
        kind = Kind.MOVIE,
        title = "T$id",
        year = "2024",
        overview = "About $id",
        rating = 7.5,
        genres = listOf("Drama"),
        posterUrl = null,
        backdropUrl = null,
    )

    private fun TestScope.state() = WatchlistState(store, this, StandardTestDispatcher(testScheduler))

    @Test
    fun loadsWhatWasSaved() = runTest {
        store.toggle(title(1))
        val state = state()
        advanceUntilIdle()
        assertEquals(listOf(title(1)), state.saved)
    }

    @Test
    fun toggleShowsAtOnceAndPersists() = runTest {
        val state = state()
        advanceUntilIdle()

        state.toggle(title(1))
        state.toggle(title(2))
        assertTrue(state.isSaved(title(1)))
        assertEquals(listOf(title(2), title(1)), state.saved)
        advanceUntilIdle()
        assertEquals(listOf(title(2), title(1)), store.all())

        state.toggle(title(1))
        assertFalse(state.isSaved(Kind.MOVIE, 1))
        advanceUntilIdle()
        assertEquals(listOf(title(2)), store.all())
    }

    @Test
    fun aLoadStillRunningDoesNotUndoAToggle() = runTest {
        store.toggle(title(1))
        val state = state()
        state.toggle(title(2))
        advanceUntilIdle()
        assertEquals(listOf(title(2), title(1)), state.saved)
    }

    @Test
    fun clearEmpties() = runTest {
        val state = state()
        state.toggle(title(1))
        state.clear()
        assertEquals(emptyList<TitleSummary>(), state.saved)
        advanceUntilIdle()
        assertEquals(emptyList<TitleSummary>(), state.saved)
        assertEquals(emptyList<TitleSummary>(), store.all())
    }
}
