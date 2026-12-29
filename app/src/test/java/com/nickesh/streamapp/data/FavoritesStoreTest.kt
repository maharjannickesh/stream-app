package com.nickesh.streamapp.data

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoritesStoreTest {
    private val cacheDir = Files.createTempDirectory("favorites").toFile()
    private val store = FavoritesStore(cacheDir)
    private val file = File(cacheDir, "favorites.json")

    @After
    fun tearDown() {
        cacheDir.deleteRecursively()
    }

    private fun channel(id: Int) = SavedChannel(
        streamId = id,
        name = "C$id",
        logoUrl = "https://photo-tmdb.com/x.png",
        epgChannelId = "c$id.us",
        region = "US",
        categoryId = "7",
    )

    @Test
    fun toggleAddsThenRemoves() {
        store.toggle(channel(1))
        store.toggle(channel(2))
        assertEquals(listOf(channel(1), channel(2)), store.all())

        // Matched by streamId, even if the provider has renamed the channel since.
        store.toggle(channel(1).copy(name = "Renamed"))
        assertEquals(listOf(channel(2)), store.all())
    }

    @Test
    fun hasReflectsState() {
        assertFalse(store.has(1))
        store.toggle(channel(1))
        assertTrue(store.has(1))
        assertFalse(store.has(2))
        store.toggle(channel(1))
        assertFalse(store.has(1))
    }

    @Test
    fun favoritesSurviveANewStore() {
        val bare = channel(1).copy(logoUrl = null, epgChannelId = null)
        store.toggle(bare)

        assertEquals(listOf(bare), FavoritesStore(cacheDir).all())
    }

    @Test
    fun fileHoldsNoStreamUrlOrPassword() {
        store.toggle(channel(1))

        val text = file.readText()
        assertTrue(text, text.contains("\"streamId\":1"))
        assertFalse(text, text.contains("/live/"))
        assertFalse(text, text.contains("password"))
    }

    @Test
    fun missingOrCorruptFileIsEmpty() {
        assertEquals(emptyList<SavedChannel>(), store.all())

        file.writeText("{not json")
        assertEquals(emptyList<SavedChannel>(), store.all())
        assertFalse(store.has(1))

        store.toggle(channel(1))
        assertEquals(listOf(channel(1)), store.all())
    }

    @Test
    fun clearForgetsEverything() {
        store.clear()
        store.toggle(channel(1))

        store.clear()

        assertFalse(file.exists())
        assertEquals(emptyList<SavedChannel>(), store.all())
    }
}
