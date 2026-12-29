package com.nickesh.streamapp.player

import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.ResumeStore
import com.nickesh.streamapp.data.TitleSummary
import com.nickesh.streamapp.data.ProviderEntry
import com.nickesh.streamapp.data.movieResume
import com.nickesh.streamapp.data.progressToSave
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val MIN = 60_000L

class SwitchGuardTest {
    private val cacheDir = Files.createTempDirectory("switch").toFile()
    private val store = ResumeStore(cacheDir)
    private val guard = SwitchGuard()
    private val film = movieResume(
        TitleSummary(2, Kind.MOVIE, "X", null, null, null, emptyList(), null, null),
        ProviderEntry(1, Kind.MOVIE, "X", 2, null, "mkv", null, null),
    )

    @After
    fun tearDown() {
        cacheDir.deleteRecursively()
    }

    /** What the player does with each save. */
    private fun save(position: Long, duration: Long) {
        if (guard.holdsBack(position, duration)) return
        progressToSave(film, store.find(film.key), position, duration, 1)?.let(store::upsert)
    }

    private fun savedPosition() = store.find(film.key)?.positionMs

    @Test
    fun aSwitchToACopyThatEndsBeforeHereKeepsTheTitle() {
        save(60 * MIN, 120 * MIN)
        guard.switching(60 * MIN, 120 * MIN)

        // Every save after it: the player sits at the end of the short copy.
        repeat(3) { save(50 * MIN, 50 * MIN) }

        assertEquals(60 * MIN, savedPosition())
    }

    @Test
    fun aSwitchThatLandsInTheLastFewPercentKeepsTheTitle() {
        save(60 * MIN, 120 * MIN)
        guard.switching(60 * MIN, 120 * MIN)

        save(60 * MIN, 62 * MIN)

        assertEquals(60 * MIN, savedPosition())
    }

    @Test
    fun switchingBackFromAShortCopyReturnsToTheSamePlace() {
        guard.switching(60 * MIN, 120 * MIN)

        assertEquals(60 * MIN, guard.switching(50 * MIN, 50 * MIN))
    }

    @Test
    fun aSwitchBetweenCopiesOfOneLengthSavesAndFinishesAsUsual() {
        assertEquals(60 * MIN, guard.switching(60 * MIN, 120 * MIN))

        save(70 * MIN, 120 * MIN)
        assertEquals(70 * MIN, savedPosition())

        save(119 * MIN, 120 * MIN)
        assertNull(savedPosition())
    }

    @Test
    fun aSecondSwitchStartsFromWherePlaybackHasGotTo() {
        guard.switching(60 * MIN, 120 * MIN)

        assertEquals(61 * MIN, guard.switching(61 * MIN, 120 * MIN))
    }

    @Test
    fun beforeTheNewLengthIsKnownTheNextSwitchKeepsThePlayersPlace() {
        guard.switching(60 * MIN, 120 * MIN)

        assertEquals(60 * MIN, guard.switching(60 * MIN, Long.MIN_VALUE + 1))
    }

    @Test
    fun rewindingAShortCopyMakesItsPlaceTheSavedOne() {
        save(60 * MIN, 120 * MIN)
        guard.switching(60 * MIN, 120 * MIN)
        save(50 * MIN, 50 * MIN)

        save(20 * MIN, 50 * MIN)

        assertEquals(20 * MIN, savedPosition())
    }

    @Test
    fun withoutASwitchWatchingToTheEndStillFinishes() {
        save(60 * MIN, 120 * MIN)

        save(120 * MIN, 120 * MIN)

        assertNull(savedPosition())
    }
}
