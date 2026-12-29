package com.nickesh.streamapp.player

import androidx.media3.common.MimeTypes

/**
 * What to tell the player a subtitle file is. Told wrongly, it parses no lines and shows nothing.
 * The extension is only asked when the [format] does not say.
 */
internal fun subtitleMimeType(format: String, url: String): String {
    val path = url.substringBefore('?')
    return when (format.lowercase()) {
        "srt", "subrip" -> MimeTypes.APPLICATION_SUBRIP
        "vtt", "webvtt" -> MimeTypes.TEXT_VTT
        else ->
            if (path.endsWith(".srt", ignoreCase = true)) MimeTypes.APPLICATION_SUBRIP
            else MimeTypes.TEXT_VTT
    }
}
