package com.nickesh.streamapp.data

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val DAY_MS = 24 * 60 * 60 * 1000L

class HomeCacheTest {
    private val cacheDir = Files.createTempDirectory("home").toFile()
    private var time = 1_000_000_000_000L
    private val cache = HomeCache(cacheDir) { time }

    @After
    fun tearDown() {
        cacheDir.deleteRecursively()
    }

    private fun title(id: Int, vararg sources: ProviderEntry) = PlayableTitle(
        TitleSummary(id, Kind.MOVIE, "T$id", "2026", "About $id", 7.5, listOf("Drama"), "p$id", "b$id"),
        sources.toList(),
    )

    private fun entry(id: Int) = ProviderEntry(id, Kind.MOVIE, "P$id", id, "2026", "1080p", "EN", "mkv")

    private val bare = PlayableTitle(
        TitleSummary(9, Kind.SERIES, "Bare", null, null, null, emptyList(), null, null),
        listOf(
            ProviderEntry(90, Kind.SERIES, "Bare 4K", null, null, "4K", null, null),
            ProviderEntry(91, Kind.SERIES, "Bare", null, null, null, null, null),
        ),
    )

    private val content = HomeContent(
        slides = listOf(title(1, entry(1)), bare),
        popular = listOf(title(2, entry(2)), title(3, entry(3), entry(4)), bare),
    )

    @Test
    fun writeThenRead_roundTrips() {
        cache.write(content)

        assertEquals(content, HomeCache(cacheDir) { time }.read())
    }

    @Test
    fun screensaverTitles_roundTrip() {
        val more = content.copy(screensaverTitles = listOf(title(5, entry(5))))
        cache.write(more)

        assertEquals(more, cache.read())
    }

    @Test
    fun read_cacheFromBeforeScreensaverTitles_stillLoads() {
        File(cacheDir, "home_content.json")
            .writeText("""{"builtAt":$time,"content":{"slides":[],"popular":[]}}""")

        assertEquals(HomeContent(emptyList(), emptyList()), cache.read())
    }

    @Test
    fun read_absent_returnsNull() {
        assertNull(cache.read())
    }

    @Test
    fun read_corrupt_returnsNull() {
        File(cacheDir, "home_content.json").writeBytes(byteArrayOf(0, 1, 2, 3))

        assertNull(cache.read())
    }

    @Test
    fun read_tooOld_returnsNull() {
        cache.write(content)
        time += 8 * DAY_MS

        assertNull(cache.read())
    }

    @Test
    fun read_recent_returnsContent() {
        cache.write(content)
        time += 6 * DAY_MS

        assertEquals(content, cache.read())
    }

    @Test
    fun clear_deletesTheCacheAndItsLeftover_andNothingElse() {
        cache.write(content)
        val leftover = File(cacheDir, "home_content.json.tmp").apply { writeText("{") }
        val other = File(cacheDir, "resume.json").apply { writeText("[]") }

        HomeCache.clear(cacheDir)

        assertFalse(File(cacheDir, "home_content.json").exists())
        assertFalse(leftover.exists())
        assertTrue(other.exists())
    }

    @Test
    fun cacheMadeBeforeAClear_writesNothing_butOneMadeAfterDoes() {
        HomeCache.clear(cacheDir)

        cache.write(content)

        assertEquals(emptyList<String>(), cacheDir.list()!!.toList())
        val next = HomeCache(cacheDir) { time }
        next.write(content)
        assertEquals(content, next.read())
    }
}
