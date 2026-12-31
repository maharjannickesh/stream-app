package com.nickesh.streamapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResumeTest {
    private val series = TitleSummary(7, Kind.SERIES, "Show", null, null, null, emptyList(), null, null)

    private fun episode(number: Int, id: Int = number) =
        episodeResume(series, ProviderEpisode(id, 1, number, "E$number", "mkv"))

    private val halfWay = episode(1).copy(positionMs = 500, durationMs = 1_000)

    @Test
    fun movieWithNoContainerIsMp4() {
        val source = ProviderEntry(3, Kind.MOVIE, "Film", 9, null, null, null, null)
        val item = movieResume(series.copy(tmdbId = 9, kind = Kind.MOVIE), source)

        assertEquals("movie-9", item.key)
        assertEquals("mp4", item.container)
        assertEquals(3, item.streamId)
    }

    @Test
    fun startsWhereTheSameEpisodeWasLeft_fromAnySource() {
        assertEquals(500, startPosition(episode(1, id = 99), halfWay))
        assertEquals(0, startPosition(episode(2), halfWay))
        assertEquals(0, startPosition(episode(1), null))
    }

    @Test
    fun progressCarriesPositionLengthAndTime() {
        assertEquals(
            episode(1).copy(positionMs = 40, durationMs = 1_000, updatedAt = 5),
            progressToSave(episode(1), null, 40, 1_000, 5),
        )
    }

    @Test
    fun queuedItemStaysQueuedUntilStarted() {
        val queued = episode(2).copy(queued = true)

        assertEquals(true, progressToSave(queued, queued, 10, 1_000, 5)?.queued)
        assertEquals(false, progressToSave(queued, queued, 30, 1_000, 5)?.queued)
        assertEquals(false, progressToSave(queued, queued, 100, 1_000, 5)?.queued)
    }

    @Test
    fun queuedEpisodeOpenedFromElsewhereStaysQueuedUntilStarted() {
        val saved = episode(2).copy(queued = true)

        assertEquals(true, progressToSave(episode(2), saved, 10, 1_000, 5)?.queued)
        assertEquals(false, progressToSave(episode(2), saved, 30, 1_000, 5)?.queued)
    }

    @Test
    fun anotherEpisodeDoesNotInheritQueued() {
        val saved = episode(2).copy(queued = true)

        // Below the start mark it is not saved at all, so the queued card stays.
        assertNull(progressToSave(episode(1), saved, 10, 1_000, 5))
        assertEquals(false, progressToSave(episode(1), saved, 30, 1_000, 5)?.queued)
    }

    @Test
    fun itemThatWasNotQueuedNeverBecomesQueued() {
        assertEquals(false, progressToSave(episode(1), null, 10, 1_000, 5)?.queued)
        assertEquals(false, progressToSave(episode(1), null, 100, 1_000, 5)?.queued)
    }

    @Test
    fun unknownLengthSavesNothing() {
        assertNull(progressToSave(episode(1), null, 40, Long.MIN_VALUE + 1, 5))
        assertNull(progressToSave(episode(1), null, 40, 0, 5))
    }

    @Test
    fun anotherEpisodeReplacesTheSavedOneOnlyOnceStarted() {
        assertNull(progressToSave(episode(2), halfWay, 29, 1_000, 5))
        assertEquals(30L, progressToSave(episode(2), halfWay, 30, 1_000, 5)?.positionMs)
        assertEquals(0L, progressToSave(episode(1), halfWay, 0, 1_000, 5)?.positionMs)
    }
}
