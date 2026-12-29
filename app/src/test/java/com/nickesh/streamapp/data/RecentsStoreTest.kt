package com.nickesh.streamapp.data

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentsStoreTest {
    private val cacheDir = Files.createTempDirectory("recents").toFile()
    private val store = RecentsStore(cacheDir)
    private val file = File(cacheDir, "recents.json")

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
    fun mostRecentIsFirst() {
        store.record(channel(1))
        store.record(channel(2))

        assertEquals(listOf(channel(2), channel(1)), store.all())
    }

    @Test
    fun replayedChannelMovesToTheFrontOnce() {
        store.record(channel(1))
        store.record(channel(2))
        val renamed = channel(1).copy(name = "Renamed")
        store.record(renamed)

        assertEquals(listOf(renamed, channel(2)), store.all())
    }

    @Test
    fun onlyFifteenAreKept() {
        (1..20).forEach { store.record(channel(it)) }

        assertEquals((20 downTo 6).toList(), store.all().map { it.streamId })
    }

    @Test
    fun recentsSurviveANewStore() {
        store.record(channel(1))
        store.record(channel(2))

        assertEquals(listOf(channel(2), channel(1)), RecentsStore(cacheDir).all())
    }

    @Test
    fun fileHoldsNoStreamUrlOrPassword() {
        store.record(channel(1))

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

        store.record(channel(1))
        assertEquals(listOf(channel(1)), store.all())
    }

    @Test
    fun clearForgetsEverything() {
        store.clear()
        store.record(channel(1))

        store.clear()

        assertFalse(file.exists())
        assertEquals(emptyList<SavedChannel>(), store.all())
    }
}
