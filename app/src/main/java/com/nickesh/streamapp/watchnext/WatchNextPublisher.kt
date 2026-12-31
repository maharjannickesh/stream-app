package com.nickesh.streamapp.watchnext

import android.annotation.SuppressLint
import android.content.ContentResolver
import android.content.Context
import androidx.core.net.toUri
import android.provider.BaseColumns
import android.util.Log
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.TvContractCompat.PreviewPrograms
import androidx.tvprovider.media.tv.TvContractCompat.WatchNextPrograms
import androidx.tvprovider.media.tv.WatchNextProgram
import com.nickesh.streamapp.data.DONE
import com.nickesh.streamapp.data.ResumeItem
import com.nickesh.streamapp.data.ResumeKind
import com.nickesh.streamapp.data.STARTED_MIN
import com.nickesh.streamapp.data.expandImage
import com.nickesh.streamapp.data.shortenImage
import java.net.URI
import java.net.URISyntaxException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val TAG = "WatchNext"
private const val SCHEME = "streamapp"
private const val HOST = "resume"
private val KEY_PATH = Regex("/([A-Za-z0-9_-]+)")

/** The address a row opens. It names the saved item and nothing else. */
fun resumeDeepLink(key: String): String = "$SCHEME://$HOST/$key"

/** The resume key [link] names, or null if it is not a well-formed resume link. */
fun resumeKeyFrom(link: String?): String? {
    val uri = try {
        URI(link ?: return null)
    } catch (_: URISyntaxException) {
        return null
    }
    if (uri.scheme != SCHEME || uri.rawAuthority != HOST) return null
    return KEY_PATH.matchEntire(uri.rawPath.orEmpty())?.groupValues?.get(1)
}

/** The saved item [link] points at; null if the link is malformed or the item is gone. */
fun resumeItemFor(link: String?, find: (String) -> ResumeItem?): ResumeItem? =
    resumeKeyFrom(link)?.let(find)

/**
 * Everything that goes into a row of the TV's Continue watching. It leaves the app, so it has no
 * stream id, file type or address other than a TMDB image.
 */
data class WatchNextRow(
    val key: String,
    val watchNextType: Int,
    val programType: Int,
    val title: String,
    val description: String?,
    val imageUrl: String?,
    /** Whether the image is a 16:9 backdrop rather than a 2:3 poster. */
    val wideImage: Boolean,
    val intentUri: String,
    val positionMs: Int,
    val durationMs: Int?,
    val engagedAt: Long,
)

fun watchNextRow(item: ResumeItem): WatchNextRow {
    // There and back drops anything that is not a TMDB image.
    val backdrop = expandImage(shortenImage(item.backdropUrl))
    return WatchNextRow(
        key = item.key,
        watchNextType = WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE,
        programType = when (item.kind) {
            ResumeKind.MOVIE -> PreviewPrograms.TYPE_MOVIE
            ResumeKind.EPISODE -> PreviewPrograms.TYPE_TV_EPISODE
        },
        title = item.title,
        description = item.subLabel,
        imageUrl = backdrop ?: expandImage(shortenImage(item.posterUrl)),
        wideImage = backdrop != null,
        intentUri = resumeDeepLink(item.key),
        positionMs = item.positionMs.toInt(),
        durationMs = item.durationMs.takeIf { it > 0 }?.toInt(),
        engagedAt = item.updatedAt,
    )
}

/** The same items as the in-app Continue Watching rail: queued, or started and unfinished. */
fun belongsInRow(item: ResumeItem): Boolean =
    item.queued || (item.progress >= STARTED_MIN && item.progress < DONE)

/** One of this app's rows as the TV holds it; [browsable] is false once the user removed it. */
data class ExistingRow(val id: Long, val key: String?, val browsable: Boolean)

/** The ids of the rows whose key is not in [keep], and of any second row for a key that is. */
fun staleRows(rows: List<ExistingRow>, keep: Set<String>): List<Long> {
    val seen = mutableSetOf<String>()
    return rows.filterNot { it.key != null && it.key in keep && seen.add(it.key) }.map { it.id }
}

/**
 * Keeps the TV's Continue watching row in step with what is saved here. Calls return at once; the
 * work runs off the main thread, one call at a time, so that two cannot insert the same row. A TV
 * that refuses or has no such row is only logged.
 */
class WatchNextPublisher(context: Context) {
    private val resolver: ContentResolver = context.applicationContext.contentResolver

    /** Adds or updates the row for [item], or removes it if it is finished, or barely
     * started and not queued. */
    fun publish(item: ResumeItem) {
        if (belongsInRow(item)) upsert(item) else remove(item.key)
    }

    private fun upsert(item: ResumeItem) = onProvider("publish") {
        val rows = rows().filter { it.key == item.key }
        // A row the user removed stays hidden however it is updated; watching again adds a new one.
        val kept = rows.firstOrNull { it.browsable }
        rows.filter { it != kept }.forEach { delete(it.id) }
        write(watchNextRow(item), kept?.id)
    }

    fun remove(key: String) = onProvider("remove") {
        rows().filter { it.key == key }.forEach { delete(it.id) }
    }

    /**
     * Makes the TV's rows match [current]: for what was cleared or left unsaved while the app was
     * not running. A row the user removed stays removed.
     */
    fun sync(current: () -> List<ResumeItem>) = onProvider("sync") {
        val items = current().filter(::belongsInRow).associateBy { it.key }
        val rows = rows()
        val stale = staleRows(rows, items.keys).toSet()
        stale.forEach(::delete)
        val kept = rows.filterNot { it.id in stale }.associateBy { it.key }
        items.values.forEach { item ->
            val row = kept[item.key]
            if (row == null || row.browsable) write(watchNextRow(item), row?.id)
        }
    }

    private fun onProvider(what: String, block: () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: Exception) {
                Log.w(TAG, "$what failed: ${e::class.simpleName}")
            }
        }
    }

    // The provider returns only this app's rows, and refuses a selection from a normal app.
    private fun rows(): List<ExistingRow> {
        val columns = arrayOf(
            BaseColumns._ID,
            TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
            TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE,
        )
        return resolver.query(WatchNextPrograms.CONTENT_URI, columns, null, null, null)?.use {
            buildList {
                while (it.moveToNext()) {
                    add(ExistingRow(it.getLong(0), it.getString(1), it.getInt(2) != 0))
                }
            }
        }.orEmpty()
    }

    private fun delete(id: Long) {
        resolver.delete(TvContractCompat.buildWatchNextProgramUri(id), null, null)
    }

    private fun write(row: WatchNextRow, id: Long?) {
        val values = row.toProgram().toContentValues()
        if (id == null) {
            resolver.insert(WatchNextPrograms.CONTENT_URI, values)
        } else {
            resolver.update(TvContractCompat.buildWatchNextProgramUri(id), values, null, null)
        }
    }

    private companion object {
        // Shared, and outliving the screen that asked: the last save is made as the player closes.
        @OptIn(ExperimentalCoroutinesApi::class)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    }
}

// The setters are public API, inherited from builders the library marks as its own.
@SuppressLint("RestrictedApi")
private fun WatchNextRow.toProgram(): WatchNextProgram {
    val program = WatchNextProgram.Builder()
    program.setWatchNextType(watchNextType)
    program.setLastEngagementTimeUtcMillis(engagedAt)
    program.setType(programType)
    program.setTitle(title)
    program.setDescription(description)
    program.setInternalProviderId(key)
    program.setIntentUri(intentUri.toUri())
    program.setLastPlaybackPositionMillis(positionMs)
    durationMs?.let { program.setDurationMillis(it) }
    imageUrl?.let {
        program.setPosterArtUri(it.toUri())
        program.setPosterArtAspectRatio(
            if (wideImage) PreviewPrograms.ASPECT_RATIO_16_9 else PreviewPrograms.ASPECT_RATIO_2_3,
        )
    }
    return program.build()
}
