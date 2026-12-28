package com.nickesh.streamapp.config

import java.io.CharConversionException
import java.io.IOException
import java.security.GeneralSecurityException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeBacking : ConfigBacking {
    val values = mutableMapOf<String, String>()
    var writes = 0
    var resets = 0
    var failReads = false
    var writeFailure: Exception? = null
    var brokenUntilReset = false

    override fun read(): String? {
        if (failReads || brokenUntilReset) throw SecurityException("cannot decrypt")
        return values["config"]
    }

    override fun write(value: String) {
        if (brokenUntilReset) throw GeneralSecurityException("cannot encrypt")
        writeFailure?.let { throw it }
        writes++
        values["config"] = value
    }

    override fun reset() {
        resets++
        brokenUntilReset = false
        values.clear()
    }
}

class ConfigStoreTest {
    private val backing = FakeBacking()
    private val seed = AppConfig("http://seed", "u", "p", "t")
    private val saved = AppConfig("http://saved", "u2", "p2", "t2", "w2", "ne")

    private fun store() = ConfigStore(backing)

    @Test
    fun load_emptyStore_seedsAndPersists() {
        assertEquals(seed, store().load(seed))
        assertEquals(seed, store().load(AppConfig()))
    }

    @Test
    fun load_seedsOnlyOnce() {
        store().load(seed)
        store().load(saved)

        assertEquals(1, backing.writes)
    }

    @Test
    fun load_savedConfig_isNotOverwritten() {
        store().save(saved)

        assertEquals(saved, store().load(seed))
        assertEquals(1, backing.writes)
    }

    @Test
    fun load_savedEmptyConfig_isNotReseeded() {
        store().save(AppConfig())

        assertEquals(AppConfig(), store().load(seed))
    }

    @Test
    fun load_readFailure_isUnconfiguredAndTouchesNothing() {
        store().save(saved)
        backing.failReads = true

        assertEquals(AppConfig(), store().load(seed))
        assertEquals(1, backing.writes)
        assertEquals(0, backing.resets)
    }

    @Test
    fun load_corruptValue_isUnconfiguredAndNotOverwritten() {
        backing.values["config"] = "{not json"

        assertEquals(AppConfig(), store().load(seed))
        assertEquals("{not json", backing.values["config"])
    }

    @Test
    fun load_unknownField_isIgnored() {
        backing.values["config"] = """{"xtreamHost":"h","later":1}"""

        assertEquals(AppConfig(xtreamHost = "h"), store().load(seed))
    }

    @Test
    fun load_seedCannotBeWritten_stillReturnsSeed() {
        backing.writeFailure = IOException("disk full")

        assertEquals(seed, store().load(seed))
    }

    @Test
    fun save_brokenStore_resetsAndPersists() {
        backing.brokenUntilReset = true

        store().save(saved)

        assertEquals(1, backing.resets)
        assertEquals(saved, store().load(seed))
    }

    @Test
    fun save_ioFailure_doesNotResetAndKeepsOldValue() {
        store().save(saved)
        backing.writeFailure = IOException("disk full")

        store().save(seed)

        assertEquals(0, backing.resets)
        assertEquals(saved, store().load(AppConfig()))
    }

    @Test
    fun save_uncommittedWrite_doesNotReset() {
        store().save(saved)
        backing.writeFailure = IllegalStateException("Config was not written")

        store().save(seed)

        assertEquals(0, backing.resets)
        assertEquals(saved, store().load(AppConfig()))
    }

    @Test
    fun openFailure_corruptKeyset_isASecurityFailure() {
        class InvalidProtocolBufferException : IOException()

        assertTrue(openFailure(InvalidProtocolBufferException()) is GeneralSecurityException)
        assertTrue(openFailure(CharConversionException()) is GeneralSecurityException)
    }

    @Test
    fun openFailure_plainIoError_isUnchanged() {
        val error = IOException("disk full")

        assertEquals(error, openFailure(error))
    }
}
