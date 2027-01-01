package com.nickesh.streamapp.data

import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException

private const val WEEK_MS = 7L * 24 * 60 * 60 * 1000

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
    suspend fun localUri(key: String, subtitle: Subtitle): String = try {
        val file = fileFor(key, subtitle)
        if (file.isFile || download(subtitle.url, file)) {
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
        val oldest = System.currentTimeMillis() - ttlMs
        root.listFiles()?.forEach { title ->
            title.listFiles()?.forEach { if (it.lastModified() < oldest) it.delete() }
            // Goes only if that emptied it.
            title.delete()
        }
    }

    // The url is what tells apart the episodes of a series, which share a key.
    private fun fileFor(key: String, subtitle: Subtitle) = File(
        File(root, hash(key)),
        hash("${subtitle.language}|${subtitle.format}|${subtitle.url}") + ".sub",
    )

    private suspend fun download(url: String, file: File): Boolean {
        val bytes = fetch(url)?.takeIf { it.isNotEmpty() } ?: return false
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

    private fun hash(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray())
        .joinToString("") { "%02x".format(it) }
}
