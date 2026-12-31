package com.nickesh.streamapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CatalogSnapshotTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val entries = listOf(
        // Identified by tmdbId, two copies, every nullable field present.
        ProviderEntry(1, Kind.MOVIE, "EN - Dune (2021) HD", 100, "2021", "mkv", "720p", "EN"),
        ProviderEntry(2, Kind.MOVIE, "Duna 4K", 100, null, null, "4K", null),
        // Name only, sharing a cleaned title.
        ProviderEntry(3, Kind.MOVIE, "Amélie (2001)", null, "2001", "mp4", null, null),
        ProviderEntry(4, Kind.MOVIE, "FR - Amélie 4K", null, null, null, "4K", "FR"),
        // Name only, whose "language prefix" is a title word, so it is found through byRawName.
        ProviderEntry(5, Kind.MOVIE, "It - Follows", null, "2014", null, null, "IT"),
        ProviderEntry(6, Kind.SERIES, "Fargo", null, null, null, null, null),
    )

    private fun title(title: String, tmdbId: Int = 999, year: String? = null, kind: Kind = Kind.MOVIE) =
        TitleSummary(tmdbId, kind, title, year, null, null, emptyList(), null, null)

    private fun written(stamp: Long = 100, appVersion: Int = 5): File {
        val file = File(tmp.root, "catalog.bin")
        assertEquals(true, CatalogSnapshot.write(file, CatalogMatcher(entries), stamp, appVersion))
        return file
    }

    @Test
    fun roundTripMatchesABuiltMatcher() {
        val original = CatalogMatcher(entries)
        val read = CatalogSnapshot.read(written(), 100, 5)
        assertNotNull(read)

        val probes = listOf(
            title("Dune", tmdbId = 100),
            title("Amélie"),
            title("Amélie", year = "2001"),
            title("Amélie", year = "1990"),
            title("It Follows"),
            title("Follows", year = "2014"),
            title("Fargo", kind = Kind.SERIES),
            title("Fargo"),
            title("Nothing"),
        )
        for (probe in probes) {
            assertEquals(probe.title, original.match(probe), read!!.match(probe))
        }
        // Guard against a fixture that proves nothing because everything is empty.
        assertEquals(listOf(2, 1), read!!.match(title("Dune", tmdbId = 100)).map { it.id })
        assertEquals(listOf(4, 3), read.match(title("Amélie")).map { it.id })
        assertEquals(listOf(5), read.match(title("It Follows")).map { it.id })
        assertEquals(original.copies(Kind.MOVIE, 100), read.copies(Kind.MOVIE, 100))
        assertEquals(original.copies(Kind.SERIES, 100), read.copies(Kind.SERIES, 100))
    }

    @Test
    fun readRejectsAStaleStamp() {
        assertNull(CatalogSnapshot.read(written(stamp = 100), 200, 5))
    }

    @Test
    fun readRejectsAnOtherAppVersion() {
        assertNull(CatalogSnapshot.read(written(appVersion = 5), 100, 6))
    }

    @Test
    fun readRejectsATruncatedFile() {
        val file = written()
        val bytes = file.readBytes()
        for (length in 0 until bytes.size) {
            file.writeBytes(bytes.copyOf(length))
            assertNull("length $length", CatalogSnapshot.read(file, 100, 5))
        }
    }

    /** A power cut can leave the file at full length with its unflushed tail as zeros. */
    @Test
    fun readRejectsAZeroFilledTail() {
        val file = written()
        val bytes = file.readBytes()
        // From just past the 20-byte header (the whole body) down to the last byte alone.
        for (from in 20 until bytes.size) {
            file.writeBytes(bytes.copyOf().also { it.fill(0, from, it.size) })
            assertNull("zeros from $from", CatalogSnapshot.read(file, 100, 5))
        }
    }

    @Test
    fun readRejectsBytesAfterTheEnd() {
        val file = written()
        file.appendBytes(byteArrayOf(0))
        assertNull(CatalogSnapshot.read(file, 100, 5))
    }

    @Test
    fun readRejectsCorruptSizesAndIndexesWithoutThrowing() {
        val file = written()
        val bytes = file.readBytes()
        // Every aligned and unaligned run of four bytes past the header, overwritten with a huge
        // and then a negative number: whatever it lands on, read must not throw.
        for (value in listOf(0x7f.toByte(), 0xff.toByte())) {
            for (at in 20..bytes.size - 4) {
                val corrupt = bytes.copyOf()
                corrupt.fill(value, at, at + 4)
                file.writeBytes(corrupt)
                CatalogSnapshot.read(file, 100, 5)
            }
        }
        // The entry count follows the 20-byte header.
        file.writeBytes(bytes.copyOf().also { it.fill(0x7f, 20, 24) })
        assertNull(CatalogSnapshot.read(file, 100, 5))
    }

    @Test
    fun readMissingFileIsNull() {
        assertNull(CatalogSnapshot.read(File(tmp.root, "absent.bin"), 100, 5))
    }

    @Test
    fun writeFailureReturnsFalseNotThrow() {
        val file = File(tmp.root, "no/such/dir/catalog.bin")
        assertFalse(CatalogSnapshot.write(file, CatalogMatcher(entries), 100, 5))
    }

    @Test
    fun failedWriteLeavesNoTempAndKeepsTheOldSnapshot() {
        val file = written()
        val before = file.readBytes()
        // Longer than writeUTF can hold.
        val tooLong = ProviderEntry(9, Kind.MOVIE, "x".repeat(70_000), 1, null, null, null, null)
        assertFalse(CatalogSnapshot.write(file, CatalogMatcher(listOf(tooLong)), 100, 5))
        assertFalse(File(file.path + ".tmp").exists())
        assertEquals(before.toList(), file.readBytes().toList())
    }
}
