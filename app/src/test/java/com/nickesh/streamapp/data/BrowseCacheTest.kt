package com.nickesh.streamapp.data

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOUR_MS = 60 * 60 * 1000L
private const val IMAGES = "https://image.tmdb.org/t/p/"

class BrowseCacheTest {
    private val cacheDir = Files.createTempDirectory("browse").toFile()
    private var time = 1_000_000_000_000L
    private val cache = BrowseCache(cacheDir) { time }

    @After
    fun tearDown() {
        cacheDir.deleteRecursively()
    }

    private fun title(
        id: Int,
        kind: Kind,
        posterUrl: String? = "${IMAGES}w342/p$id.jpg",
        backdropUrl: String? = "${IMAGES}w1280/b$id.jpg",
    ) = PlayableTitle(
        TitleSummary(id, kind, "T$id", "2026", "About $id", 7.5, listOf("Drama"), posterUrl, backdropUrl),
        listOf(ProviderEntry(id * 10, kind, "P$id", id, "2026", "mkv", "1080p", "EN")),
    )

    private fun home(kind: Kind, first: Int) = CategoryHome(
        hero = listOf(title(first, kind), title(first + 1, kind, posterUrl = null, backdropUrl = null)),
        rails = listOf(GenreRail(18, "Drama", listOf(title(first + 2, kind)))),
    )

    @Test
    fun writeThenRead_roundTripsEachKindInItsOwnFile() {
        val movies = home(Kind.MOVIE, 1)
        val series = home(Kind.SERIES, 100)

        cache.write(Kind.MOVIE, movies)
        cache.write(Kind.SERIES, series)

        val reread = BrowseCache(cacheDir) { time }
        assertEquals(movies, reread.read(Kind.MOVIE))
        assertEquals(series, reread.read(Kind.SERIES))
        assertTrue(File(cacheDir, "browse_movie.json").isFile)
        assertTrue(File(cacheDir, "browse_series.json").isFile)
    }

    @Test
    fun read_absent_returnsNull() {
        cache.write(Kind.MOVIE, home(Kind.MOVIE, 1))

        assertNull(cache.read(Kind.SERIES))
    }

    @Test
    fun read_corrupt_returnsNull() {
        File(cacheDir, "browse_movie.json").writeBytes(byteArrayOf(0, 1, 2, 3))

        assertNull(cache.read(Kind.MOVIE))
    }

    @Test
    fun read_withinADay_returnsContent() {
        val movies = home(Kind.MOVIE, 1)
        cache.write(Kind.MOVIE, movies)
        time += 24 * HOUR_MS

        assertEquals(movies, cache.read(Kind.MOVIE))
    }

    @Test
    fun read_olderThanADay_returnsNull() {
        cache.write(Kind.MOVIE, home(Kind.MOVIE, 1))
        time += 24 * HOUR_MS + 1

        assertNull(cache.read(Kind.MOVIE))
    }

    @Test
    fun write_putsNoAddressOrCredentialOnDisk() {
        val stream = "http://provider.example:8080/live/someuser/s3cretpass/7.ts"
        val tainted = title(7, Kind.MOVIE, posterUrl = stream, backdropUrl = stream)
        val movies = home(Kind.MOVIE, 1)

        cache.write(Kind.MOVIE, movies.copy(hero = movies.hero + tainted))

        val json = File(cacheDir, "browse_movie.json").readText()
        listOf("http", "provider.example", "someuser", "s3cretpass", "/live/", "/movie/", "/series/")
            .forEach { assertFalse(it, it in json) }
        assertTrue("tmdb:w342/p1.jpg" in json)
        // An address that is not a TMDB image is dropped rather than kept.
        val read = cache.read(Kind.MOVIE)!!.hero.last().summary
        assertNull(read.posterUrl)
        assertNull(read.backdropUrl)
    }

    @Test
    fun clear_deletesEveryBrowseFile_andNothingElse() {
        cache.write(Kind.MOVIE, home(Kind.MOVIE, 1))
        cache.write(Kind.SERIES, home(Kind.SERIES, 100))
        val leftover = File(cacheDir, "browse_movie.json.tmp").apply { writeText("{") }
        val other = File(cacheDir, "resume.json").apply { writeText("[]") }

        BrowseCache.clear(cacheDir)

        assertFalse(File(cacheDir, "browse_movie.json").exists())
        assertFalse(File(cacheDir, "browse_series.json").exists())
        assertFalse(leftover.exists())
        assertTrue(other.exists())
    }

    @Test
    fun cacheMadeBeforeAClear_writesNothing_butOneMadeAfterDoes() {
        BrowseCache.clear(cacheDir)

        cache.write(Kind.MOVIE, home(Kind.MOVIE, 1))

        assertEquals(emptyList<String>(), cacheDir.list()!!.toList())
        val next = BrowseCache(cacheDir) { time }
        next.write(Kind.MOVIE, home(Kind.MOVIE, 1))
        assertEquals(home(Kind.MOVIE, 1), next.read(Kind.MOVIE))
    }
}
