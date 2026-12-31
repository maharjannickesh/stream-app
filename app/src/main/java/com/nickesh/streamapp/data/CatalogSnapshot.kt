package com.nickesh.streamapp.data

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.IdentityHashMap

/**
 * A [CatalogMatcher]'s built indexes on disk, so that a later launch can skip parsing the catalog
 * and building them again.
 *
 * A header (magic, [FORMAT_VERSION], app version, catalog stamp), then every entry once, then the
 * three maps, which refer to entries by their position in that table, and an end marker that must be
 * the last thing in the file.
 */
object CatalogSnapshot {
    /**
     * Bump whenever the on-disk shape or its meaning changes: CatalogMatcher's index-building or
     * normalize/NameTags key logic, or ProviderEntry's fields (a new field is silently dropped on
     * load unless writeEntry/readEntry and this version both change).
     */
    const val FORMAT_VERSION: Int = 1

    private const val MAGIC = 0x58534E50 // "XSNP"
    private const val END_MAGIC = 0x58454E44 // "XEND"
    private const val BUFFER_BYTES = 64 * 1024

    /** The most room set aside on the word of a count in the file; past it, collections grow. */
    private const val MAX_INITIAL_CAPACITY = 1 shl 18

    /** Replaces [file] with a snapshot of [matcher]. On failure returns false and leaves [file] as it was. */
    fun write(file: File, matcher: CatalogMatcher, catalogStamp: Long, appVersion: Int): Boolean {
        val temp = File(file.path + ".tmp")
        val written = try {
            val stream = FileOutputStream(temp)
            DataOutputStream(stream.buffered(BUFFER_BYTES)).use { out ->
                out.writeInt(MAGIC)
                out.writeInt(FORMAT_VERSION)
                out.writeInt(appVersion)
                out.writeLong(catalogStamp)
                out.writeIndexes(matcher)
                out.writeInt(END_MAGIC)
                // On disk before the rename, so a power cut cannot leave a half-written snapshot.
                out.flush()
                stream.fd.sync()
            }
            temp.renameTo(file)
        } catch (e: IOException) {
            // Includes a string too long for writeUTF.
            false
        } catch (e: SecurityException) {
            false
        }
        if (!written) temp.delete()
        return written
    }

    /**
     * The matcher saved in [file], or null if there is none, it cannot be read, or it was written
     * for another format, app version or catalog.
     */
    fun read(file: File, catalogStamp: Long, appVersion: Int): CatalogMatcher? = try {
        DataInputStream(file.inputStream().buffered(BUFFER_BYTES)).use { input ->
            val current = input.readInt() == MAGIC &&
                input.readInt() == FORMAT_VERSION &&
                input.readInt() == appVersion &&
                input.readLong() == catalogStamp
            if (!current) return@use null
            // Everything counted takes at least four bytes.
            val matcher = input.readIndexes(maxCount = file.length() / 4)
            // Zeros left by a lost write can parse as empty lists and maps; the marker cannot.
            matcher.takeIf { input.readInt() == END_MAGIC && input.read() == -1 }
        }
    } catch (e: IOException) {
        null
    } catch (e: RuntimeException) {
        // A damaged kind or entry position.
        null
    }

    private fun DataOutputStream.writeIndexes(matcher: CatalogMatcher) {
        val maps = listOf(matcher.idIndex, matcher.titleIndex, matcher.rawNameIndex)
        val positions = IdentityHashMap<ProviderEntry, Int>()
        val table = ArrayList<ProviderEntry>()
        for (map in maps) {
            for (list in map.values) {
                for (entry in list) {
                    if (entry !in positions) {
                        positions[entry] = table.size
                        table.add(entry)
                    }
                }
            }
        }

        writeInt(table.size)
        table.forEach { writeEntry(it) }

        fun <K> writeMap(map: Map<K, List<ProviderEntry>>, writeKey: (K) -> Unit) {
            writeInt(map.size)
            for ((key, list) in map) {
                writeKey(key)
                writeInt(list.size)
                list.forEach { writeInt(positions.getValue(it)) }
            }
        }

        val writeNameKey = { key: Pair<Kind, String> ->
            writeInt(key.first.ordinal)
            writeUTF(key.second)
        }
        writeMap(matcher.idIndex) { (kind, tmdbId) ->
            writeInt(kind.ordinal)
            writeOptionalInt(tmdbId)
        }
        writeMap(matcher.titleIndex, writeNameKey)
        writeMap(matcher.rawNameIndex, writeNameKey)
    }

    private fun DataInputStream.readIndexes(maxCount: Long): CatalogMatcher {
        fun readCount(): Int = readInt().also { if (it < 0 || it > maxCount) throw IOException() }

        val size = readCount()
        val table = ArrayList<ProviderEntry>(minOf(size, MAX_INITIAL_CAPACITY))
        repeat(size) { table.add(readEntry()) }

        fun <K> readMap(readKey: () -> K): Map<K, List<ProviderEntry>> {
            val keys = readCount()
            val map = HashMap<K, List<ProviderEntry>>(minOf(keys, MAX_INITIAL_CAPACITY) * 4 / 3 + 1)
            repeat(keys) {
                val key = readKey()
                val count = readCount()
                val list = ArrayList<ProviderEntry>(minOf(count, MAX_INITIAL_CAPACITY))
                repeat(count) { list.add(table[readInt()]) }
                map[key] = list
            }
            return map
        }

        val readNameKey = { readKind() to readUTF() }
        val byId = readMap { readKind() to readOptionalInt() }
        val byTitle = readMap(readNameKey)
        val byRawName = readMap(readNameKey)
        return CatalogMatcher(byId, byTitle, byRawName)
    }

    private fun DataOutputStream.writeEntry(entry: ProviderEntry) {
        writeInt(entry.id)
        writeInt(entry.kind.ordinal)
        writeUTF(entry.rawName)
        writeOptionalInt(entry.tmdbId)
        writeOptionalString(entry.year)
        writeOptionalString(entry.container)
        writeOptionalString(entry.quality)
        writeOptionalString(entry.language)
    }

    // Arguments are evaluated in the order written, which is the order writeEntry wrote them.
    private fun DataInputStream.readEntry() = ProviderEntry(
        id = readInt(),
        kind = readKind(),
        rawName = readUTF(),
        tmdbId = readOptionalInt(),
        year = readOptionalString(),
        container = readOptionalString(),
        quality = readOptionalString(),
        language = readOptionalString(),
    )

    private fun DataInputStream.readKind(): Kind = Kind.entries[readInt()]

    private fun DataOutputStream.writeOptionalInt(value: Int?) {
        writeBoolean(value != null)
        if (value != null) writeInt(value)
    }

    private fun DataInputStream.readOptionalInt(): Int? = if (readBoolean()) readInt() else null

    private fun DataOutputStream.writeOptionalString(value: String?) {
        writeBoolean(value != null)
        if (value != null) writeUTF(value)
    }

    private fun DataInputStream.readOptionalString(): String? = if (readBoolean()) readUTF() else null
}
