package com.nickesh.streamapp.data

import java.io.File
import java.io.IOException
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream

/**
 * [existing] with [add] at the front, trimmed, without its older spellings that differ only in case,
 * and no longer than [max]. A blank [add] changes nothing.
 */
fun updatedRecents(existing: List<String>, add: String, max: Int = 5): List<String> {
    val query = add.trim()
    if (query.isEmpty()) return existing
    return (listOf(query) + existing.filterNot { it.equals(query, ignoreCase = true) }).take(max)
}

/**
 * The last searches of each kind, most recent first, kept on disk. Holds only what the user typed.
 * Reads and writes block.
 */
@OptIn(ExperimentalSerializationApi::class)
class RecentSearchStore(private val file: File, private val max: Int = 5) {
    private val temp = File(file.path + ".tmp")

    @Synchronized
    fun recent(kind: Kind): List<String> = read()[kind].orEmpty()

    @Synchronized
    fun add(kind: Kind, query: String) = update(kind) { updatedRecents(it, query, max) }

    @Synchronized
    fun remove(kind: Kind, query: String) = update(kind) { it - query }

    @Synchronized
    fun clear(kind: Kind) = update(kind) { emptyList() }

    private fun update(kind: Kind, change: (List<String>) -> List<String>) {
        val saved = read()
        write(saved + (kind to change(saved[kind].orEmpty())))
    }

    private fun read(): Map<Kind, List<String>> = try {
        file.inputStream().buffered().use { Json.decodeFromStream<Map<Kind, List<String>>>(it) }
    } catch (_: IOException) {
        emptyMap()
    } catch (_: IllegalArgumentException) { // includes SerializationException
        emptyMap()
    }

    private fun write(searches: Map<Kind, List<String>>) {
        try {
            temp.outputStream().buffered().use { Json.encodeToStream(searches, it) }
            // Renamed into place so a killed process never leaves half a file.
            if (!temp.renameTo(file)) temp.delete()
        } catch (_: IOException) {
            temp.delete()
        }
    }
}
