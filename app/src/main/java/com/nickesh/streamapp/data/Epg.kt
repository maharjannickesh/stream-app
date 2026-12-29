package com.nickesh.streamapp.data

import java.nio.ByteBuffer
import java.util.Base64

/** One guide listing, its text already decoded. Times are in epoch seconds. */
data class EpgEntry(
    val title: String,
    val desc: String?,
    val startTs: Long,
    val stopTs: Long,
    val nowPlaying: Boolean,
)

/** What a channel is showing and, if the guide says, what comes [next]. */
data class NowPlaying(val title: String, val next: String?, val startTs: Long, val stopTs: Long) {
    /** How much of the programme has gone by, from 0 to 1. */
    fun progress(nowMs: Long): Float {
        if (stopTs <= startTs) return 0f
        return ((nowMs / 1000 - startTs).toFloat() / (stopTs - startTs)).coerceIn(0f, 1f)
    }
}

object Epg {
    /**
     * The provider sends guide text as base64, but not always. Anything that is not padded base64
     * of UTF-8 text comes back as it was: short plain words are often valid base64 too.
     */
    fun decode(raw: String): String {
        if (raw.length % 4 != 0) return raw
        val text = try {
            // A new decoder reports bad UTF-8 instead of replacing it.
            Charsets.UTF_8.newDecoder()
                .decode(ByteBuffer.wrap(Base64.getDecoder().decode(raw)))
                .toString()
        } catch (_: IllegalArgumentException) {
            return raw
        } catch (_: CharacterCodingException) {
            return raw
        }
        return if (text.any { it.isISOControl() && !it.isWhitespace() }) raw else text
    }

    /** The listing the guide flags as current, else the one whose times span [nowMs]. */
    fun select(entries: List<EpgEntry>, nowMs: Long): NowPlaying? {
        val now = nowMs / 1000
        val at = entries.indexOfFirst { it.nowPlaying }.takeIf { it >= 0 }
            ?: entries.indexOfFirst { now >= it.startTs && now < it.stopTs }
        val current = entries.getOrNull(at) ?: return null
        return NowPlaying(current.title, entries.getOrNull(at + 1)?.title, current.startTs, current.stopTs)
    }
}
