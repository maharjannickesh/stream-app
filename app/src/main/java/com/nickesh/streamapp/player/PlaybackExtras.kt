package com.nickesh.streamapp.player

import android.view.KeyEvent
import com.nickesh.streamapp.data.ProviderEntry
import com.nickesh.streamapp.data.ProviderEpisode
import com.nickesh.streamapp.data.ResumeItem
import com.nickesh.streamapp.data.nextEpisode

/** The next episode to offer: enough to start it and to list its copies. */
data class NextEpisode(
    val url: String,
    val label: String,
    val resume: ResumeItem,
    val sources: List<PlayerSource>,
) {
    // The url carries the provider password.
    override fun toString() = "NextEpisode(label=$label)"
}

/** What a player resolves once it is up: the copies of what is playing, and the next episode. */
data class PlaybackExtras(
    val sources: List<PlayerSource>,
    val next: NextEpisode?,
)

/**
 * The episode after [current] across [copies] (each a provider copy of the series with its
 * episodes by season), or null at the end of the series / when the current episode is not found.
 * [current] must be an EPISODE resume item (season and episode set).
 */
fun nextEpisodeFrom(
    current: ResumeItem,
    copies: List<Pair<ProviderEntry, Map<Int, List<ProviderEpisode>>>>,
    episodeUrl: (ProviderEpisode) -> String,
): NextEpisode? {
    val season = current.season ?: return null
    val number = current.episode ?: return null
    // The first copy that has what is playing is the one whose order is followed.
    val (_, bySeason) = copies.firstOrNull { (_, bySeason) ->
        bySeason[season].orEmpty().any { it.number == number }
    } ?: return null
    val target = nextEpisode(bySeason, season, number) ?: return null
    val sources = episodeSourcesFrom(copies, target.season, target.number, episodeUrl)
    if (sources.isEmpty()) return null
    val resume = current.copy(
        streamId = target.id,
        container = target.container,
        season = target.season,
        episode = target.number,
        subLabel = "S${target.season} · E${target.number}",
        positionMs = 0,
        durationMs = 0,
        updatedAt = 0,
        queued = false,
    )
    val label = "${current.title} · S${target.season} E${target.number}"
    return NextEpisode(episodeUrl(target), label, resume, sources)
}

const val NEXT_WINDOW_MS = 30_000L

/** Whether to offer "Play next episode": a seekable stream with a next episode, near its end. */
fun shouldShowNextButton(live: Boolean, durationMs: Long, positionMs: Long, hasNext: Boolean): Boolean =
    !live && hasNext && durationMs > 0 && durationMs - positionMs <= NEXT_WINDOW_MS

/** Whether this press pauses or resumes: OK on the bare picture. With the controls up, OK is theirs. */
fun togglesPlayOnOk(keyCode: Int, controlsShown: Boolean): Boolean = !controlsShown &&
    (keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
        keyCode == KeyEvent.KEYCODE_ENTER ||
        keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
