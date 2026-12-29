package com.nickesh.streamapp.player

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleMimeTest {
    private val bare = "https://h/c/x/id/1?format=x"

    @Test
    fun srtIsSubrip() {
        listOf("srt", "SRT", "subrip").forEach {
            assertEquals(MimeTypes.APPLICATION_SUBRIP, subtitleMimeType(it, bare))
        }
    }

    @Test
    fun vttIsVtt() {
        listOf("vtt", "VTT", "webvtt").forEach {
            assertEquals(MimeTypes.TEXT_VTT, subtitleMimeType(it, bare))
        }
    }

    @Test
    fun theStatedFormatWinsOverTheExtension() {
        assertEquals(MimeTypes.APPLICATION_SUBRIP, subtitleMimeType("srt", "https://h/1.vtt"))
    }

    @Test
    fun withNoFormatTheExtensionDecides() {
        assertEquals(MimeTypes.APPLICATION_SUBRIP, subtitleMimeType("", "https://h/1.srt"))
        assertEquals(MimeTypes.APPLICATION_SUBRIP, subtitleMimeType("", "https://h/1.SRT?tok=a"))
        assertEquals(MimeTypes.TEXT_VTT, subtitleMimeType("", "https://h/1.vtt"))
    }

    @Test
    fun withNoHintItIsTakenForVtt() {
        assertEquals(MimeTypes.TEXT_VTT, subtitleMimeType("", bare))
    }
}
