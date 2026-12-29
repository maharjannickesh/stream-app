package com.nickesh.streamapp.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ContentCachesTest {
    @get:Rule val folder = TemporaryFolder()

    private val contentFiles = listOf(
        "provider_catalog.json",
        "provider_catalog.json.tmp",
        "home_content.json",
        "browse_movie.json",
        "browse_series.json",
        "live_categories.json",
        "live_ch_7.json",
        "live_ch_invalidated",
    )
    private val personalFiles = listOf("resume.json", "favorites.json", "recents.json")

    private fun fill() = (contentFiles + personalFiles).forEach { folder.newFile(it).writeText(it) }

    private fun left() = folder.root.list().orEmpty().sorted()

    @Test
    fun `clearing removes every content cache and keeps the personal files as they were`() {
        fill()

        clearContentCaches(folder.root)

        assertEquals(personalFiles.sorted(), left())
        personalFiles.forEach { assertEquals(it, File(folder.root, it).readText()) }
    }

    @Test
    fun `favorites and recents are still readable after clearing`() {
        val channel = SavedChannel(1, "News", null, null, "US", "7")
        FavoritesStore(folder.root).toggle(channel)
        RecentsStore(folder.root).record(channel)

        clearContentCaches(folder.root)

        assertEquals(listOf(channel), FavoritesStore(folder.root).all())
        assertEquals(listOf(channel), RecentsStore(folder.root).all())
    }

    @Test
    fun `a cache made before clearing cannot write the old content back`() {
        val before = BrowseCache(folder.root)

        clearContentCaches(folder.root)
        before.write(Kind.MOVIE, CategoryHome(emptyList(), emptyList()))

        assertFalse(File(folder.root, "browse_movie.json").exists())
    }

    @Test
    fun `a home cache made before an account change cannot write the old home back`() {
        val before = HomeCache(folder.root)
        fill()

        clearForAccountChange(folder.root, serverChanged = false)
        before.write(HomeContent(emptyList(), emptyList()))

        assertEquals(personalFiles.sorted(), left())
    }

    @Test
    fun `clearing an empty directory does nothing`() {
        clearContentCaches(folder.root)

        assertTrue(left().isEmpty())
    }

    @Test
    fun `an account change on the same server keeps watch progress`() {
        fill()

        clearForAccountChange(folder.root, serverChanged = false)

        assertEquals(personalFiles.sorted(), left())
    }

    @Test
    fun `another server drops watch progress and leaves favorites and recents to the caller`() {
        fill()

        clearForAccountChange(folder.root, serverChanged = true)

        assertEquals(listOf("favorites.json", "recents.json"), left())
    }
}
