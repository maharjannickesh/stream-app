package com.nickesh.streamapp.watchnext

import androidx.tvprovider.media.tv.TvContractCompat.PreviewPrograms
import androidx.tvprovider.media.tv.TvContractCompat.WatchNextPrograms
import com.nickesh.streamapp.data.ResumeItem
import com.nickesh.streamapp.data.ResumeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val POSTER = "https://image.tmdb.org/t/p/w500/poster.jpg"
private const val BACKDROP = "https://image.tmdb.org/t/p/w1280/back.jpg"

class WatchNextPublisherTest {
    private val episode = ResumeItem(
        key = "series-7",
        kind = ResumeKind.EPISODE,
        tmdbId = 7,
        title = "Show",
        posterUrl = POSTER,
        backdropUrl = BACKDROP,
        subLabel = "S1 · E3",
        streamId = 98765,
        container = "mkv",
        season = 1,
        episode = 3,
        positionMs = 600_000,
        durationMs = 2_400_000,
        updatedAt = 42,
    )

    @Test
    fun mapsAnEpisodeToAContinueRow() {
        assertEquals(
            WatchNextRow(
                key = "series-7",
                watchNextType = WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE,
                programType = PreviewPrograms.TYPE_TV_EPISODE,
                title = "Show",
                description = "S1 · E3",
                imageUrl = BACKDROP,
                wideImage = true,
                intentUri = "streamapp://resume/series-7",
                positionMs = 600_000,
                durationMs = 2_400_000,
                engagedAt = 42,
            ),
            watchNextRow(episode),
        )
    }

    @Test
    fun aMovieWithOnlyAPosterUsesIt() {
        val row = watchNextRow(
            episode.copy(kind = ResumeKind.MOVIE, backdropUrl = null, subLabel = null),
        )

        assertEquals(PreviewPrograms.TYPE_MOVIE, row.programType)
        assertEquals(POSTER, row.imageUrl)
        assertFalse(row.wideImage)
        assertNull(row.description)
    }

    @Test
    fun noImageAndUnknownLengthAreLeftOut() {
        val row = watchNextRow(episode.copy(posterUrl = null, backdropUrl = null, durationMs = 0))

        assertNull(row.imageUrl)
        assertNull(row.durationMs)
    }

    /** A provider's own artwork address can carry its host and the account. */
    @Test
    fun onlyTmdbImagesReachTheRow() {
        val secret = "http://provider.example:8080/user/pass/98765.jpg"
        val row = watchNextRow(episode.copy(posterUrl = secret, backdropUrl = secret))

        assertNull(row.imageUrl)
        assertFalse(row.toString().contains("provider.example"))
        assertFalse(row.toString().contains("98765"))
    }

    @Test
    fun onlyStartedAndUnfinishedItemsBelongInTheRow() {
        fun at(position: Long) = episode.copy(positionMs = position, durationMs = 1_000)

        assertFalse(belongsInRow(at(29)))
        assertTrue(belongsInRow(at(30)))
        assertTrue(belongsInRow(at(949)))
        assertFalse(belongsInRow(at(950)))
    }

    @Test
    fun aQueuedEpisodeBelongsInTheRowBeforeItIsStarted() {
        assertTrue(belongsInRow(episode.copy(queued = true, positionMs = 0, durationMs = 0)))
    }

    @Test
    fun deepLinkRoundTrips() {
        assertEquals("series-7", resumeKeyFrom(resumeDeepLink("series-7")))
    }

    @Test
    fun otherLinksHaveNoKey() {
        listOf(
            null,
            "",
            "not a link %%",
            "streamapp://resume",
            "streamapp://resume/",
            "streamapp://resume/a/b",
            "streamapp://resume/%2e%2e",
            "streamapp://other/series-7",
            "https://resume/series-7",
        ).forEach { assertNull(it, resumeKeyFrom(it)) }
    }

    @Test
    fun aLinkFindsItsSavedItem() {
        val saved = mapOf(episode.key to episode)

        assertEquals(episode, resumeItemFor("streamapp://resume/series-7", saved::get))
        assertNull(resumeItemFor("streamapp://resume/movie-1", saved::get))
    }

    @Test
    fun aMalformedLinkLooksNothingUp() {
        assertNull(resumeItemFor("streamapp://resume/", { error("looked up $it") }))
    }

    @Test
    fun staleRowsAreThoseNotKeptAndRepeats() {
        val rows = listOf(
            ExistingRow(1, "movie-1", browsable = true),
            ExistingRow(2, "movie-2", browsable = true),
            ExistingRow(3, "movie-1", browsable = true),
            ExistingRow(4, null, browsable = true),
        )

        assertEquals(listOf(2L, 3L, 4L), staleRows(rows, keep = setOf("movie-1")))
    }
}
