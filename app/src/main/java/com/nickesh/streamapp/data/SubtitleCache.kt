package com.nickesh.streamapp.data

import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException

private const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
private val BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

/**
 * The subtitle files picked during playback, one directory for each resume key. Both names are
 * hashes, and nothing here logs. Reads and writes files, so call it off the main thread.
 */
class SubtitleCache(
    private val root: File,
    private val fetch: suspend (String) -> ByteArray?,
    private val ttlMs: Long = WEEK_MS,
) {
    /**
     * A file: address of [subtitle], downloaded first if need be. Its own address when that
     * cannot be done.
     */
    suspend fun localUri(key: String, subtitle: Subtitle, season: Int?, episode: Int?): String = try {
        val file = fileFor(key, subtitle, season, episode)
        if (isFresh(file) || download(subtitle.url, file)) {
            "file://" + file.absoluteFile.toURI().rawPath
        } else {
            subtitle.url
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        subtitle.url
    }

    /** Forgets every subtitle kept for [key]. */
    fun purge(key: String) {
        File(root, hash(key)).deleteRecursively()
    }

    /** Deletes what was downloaded longer ago than the time to live. */
    fun sweep() {
        val oldest = oldestKept()
        root.listFiles()?.forEach { title ->
            title.listFiles()?.forEach { if (it.lastModified() < oldest) it.delete() }
            // Goes only if that emptied it.
            title.delete()
        }
    }

    private fun oldestKept() = System.currentTimeMillis() - ttlMs

    private fun isFresh(file: File) = file.isFile && file.lastModified() >= oldestKept()

    // Not the url, which can change between searches. Episodes of a series share a key.
    private fun fileFor(key: String, subtitle: Subtitle, season: Int?, episode: Int?) = File(
        File(root, hash(key)),
        hash("$season|$episode|${subtitle.language}|${subtitle.display}|${subtitle.format}") +
            ".sub",
    )

    private suspend fun download(url: String, file: File): Boolean {
        val bytes = fetch(url)?.takeIf(::looksLikeSubtitle) ?: return false
        val directory = file.parentFile ?: return false
        directory.mkdirs()
        val temp = File.createTempFile("sub", ".tmp", directory)
        try {
            temp.writeBytes(bytes)
            // Renamed into place so a killed process never leaves half a file.
            return temp.renameTo(file)
        } finally {
            temp.delete()
        }
    }

    /** False for nothing at all, and for the HTML or XML of an error page sent as a success. */
    private fun looksLikeSubtitle(bytes: ByteArray): Boolean {
        val marked = bytes.size >= BOM.size && BOM.indices.all { bytes[it] == BOM[it] }
        val first = bytes.drop(if (marked) BOM.size else 0)
            .firstOrNull { !it.toInt().toChar().isWhitespace() }
        return first != null && first != '<'.code.toByte()
    }

    private fun hash(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray())
        .joinToString("") { "%02x".format(it) }
}
