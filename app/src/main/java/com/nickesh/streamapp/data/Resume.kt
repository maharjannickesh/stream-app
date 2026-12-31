package com.nickesh.streamapp.data

/** A movie about to be played from [source], with no progress yet. */
fun movieResume(summary: TitleSummary, source: ProviderEntry) = ResumeItem(
    key = "movie-${summary.tmdbId}",
    kind = ResumeKind.MOVIE,
    tmdbId = summary.tmdbId,
    title = summary.title,
    posterUrl = summary.posterUrl,
    backdropUrl = summary.backdropUrl,
    subLabel = null,
    streamId = source.id,
    container = source.container ?: DEFAULT_CONTAINER,
    positionMs = 0,
    durationMs = 0,
    updatedAt = 0,
)

/** An episode of the series [summary] about to be played, with no progress yet. */
fun episodeResume(summary: TitleSummary, episode: ProviderEpisode) = ResumeItem(
    key = "series-${summary.tmdbId}",
    kind = ResumeKind.EPISODE,
    tmdbId = summary.tmdbId,
    title = summary.title,
    posterUrl = summary.posterUrl,
    backdropUrl = summary.backdropUrl,
    subLabel = "S${episode.season} · E${episode.number}",
    streamId = episode.id,
    container = episode.container,
    season = episode.season,
    episode = episode.number,
    positionMs = 0,
    durationMs = 0,
    updatedAt = 0,
)

/** Whether both are the same movie or episode, from whichever source. A series has one key. */
private fun ResumeItem.sameVideoAs(other: ResumeItem) =
    key == other.key && season == other.season && episode == other.episode

/** Where to start [playing], given what is [saved] under its key. */
fun startPosition(playing: ResumeItem, saved: ResumeItem?): Long =
    if (saved != null && saved.sameVideoAs(playing)) saved.positionMs else 0

/**
 * What to save for [playing] at [positionMs], or null to leave the store alone: the length is not
 * known yet, or an episode barely begun would replace the place saved in another one.
 */
fun progressToSave(
    playing: ResumeItem,
    saved: ResumeItem?,
    positionMs: Long,
    durationMs: Long,
    now: Long,
): ResumeItem? {
    // Covers Media3's "unknown", which is negative.
    if (durationMs <= 0 || positionMs < 0) return null
    val replacesAnother = saved != null && !saved.sameVideoAs(playing)
    // A queued episode stays queued until started, wherever it was opened from.
    val wasQueued = playing.queued || (!replacesAnother && saved?.queued == true)
    val item = playing.copy(positionMs = positionMs, durationMs = durationMs, updatedAt = now)
        .let { it.copy(queued = wasQueued && it.progress < STARTED_MIN) }
    return item.takeUnless { replacesAnother && it.progress < STARTED_MIN }
}
