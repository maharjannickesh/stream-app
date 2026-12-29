package com.nickesh.streamapp.ui.settings

import com.nickesh.streamapp.config.AppConfig
import com.nickesh.streamapp.refresh.RefreshState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLogicTest {
    private val config = AppConfig("http://tv.example", "user", "pass", "tmdb")

    @Test
    fun `saving trims and gives a bare server address a scheme`() {
        val saved = AppConfig(" tv.example:8080/ ", " user ", " pass ", " tmdb ", " wyzie ").normalized()

        assertEquals(AppConfig("http://tv.example:8080", "user", "pass", "tmdb", "wyzie"), saved)
    }

    @Test
    fun `an https or empty server address keeps its scheme`() {
        assertEquals("https://tv.example", config.copy(xtreamHost = "https://tv.example/").normalized().xtreamHost)
        assertEquals("", AppConfig().normalized().xtreamHost)
    }

    @Test
    fun `only a change the clients are built from needs a rebuild`() {
        assertFalse(needsRebuild(config, config.copy(wyzieKey = "w", subtitleLang = "fr")))
        assertTrue(needsRebuild(config, config.copy(xtreamHost = "http://other.example")))
        assertTrue(needsRebuild(config, config.copy(xtreamUser = "other")))
        assertTrue(needsRebuild(config, config.copy(xtreamPass = "other")))
        assertTrue(needsRebuild(config, config.copy(tmdbKey = "other")))
    }

    @Test
    fun `a new TMDB key leaves the provider caches valid`() {
        assertFalse(accountChanged(config, config.copy(tmdbKey = "other")))
        assertTrue(accountChanged(config, config.copy(xtreamUser = "other")))
    }

    @Test
    fun `a save that only normalizes the stored values is no account change`() {
        val stored = config.copy(xtreamHost = " http://tv.example/ ", xtreamUser = "user ", tmdbKey = " tmdb")
        val saved = stored.normalized()

        assertFalse(needsRebuild(stored, saved))
        assertFalse(accountChanged(stored, saved))
        assertFalse(serverChanged(stored, saved))
    }

    @Test
    fun `only leaving a real server counts as a server change`() {
        assertTrue(serverChanged(config, config.copy(xtreamHost = "http://other.example")))
        assertFalse(serverChanged(config, config.copy(xtreamUser = "other")))
        assertFalse(serverChanged(AppConfig(), config))
        assertFalse(serverChanged(config.copy(xtreamHost = "  "), config))
    }

    @Test
    fun `favorites and recents are cleared only for another server`() {
        assertFalse(shouldClearLiveSaves(config, config.copy(xtreamPass = "other")))
        assertFalse(shouldClearLiveSaves(config, config.copy(xtreamUser = "other")))
        assertTrue(shouldClearLiveSaves(config, config.copy(xtreamHost = "http://other.example")))
    }

    @Test
    fun `toggling a region adds it at the end or removes it`() {
        assertEquals(listOf("US", "UK", "CA"), liveRegionsAfterToggle(listOf("US", "UK"), "CA"))
        assertEquals(listOf("US", "NEPAL"), liveRegionsAfterToggle(listOf("US", "UK", "NEPAL"), "UK"))
    }

    @Test
    fun `the last region can be turned off`() {
        assertEquals(emptyList<String>(), liveRegionsAfterToggle(listOf("US"), "US"))
    }

    @Test
    fun `the signature is of the regions in effect`() {
        val defaults = config.copy(liveRegions = listOf("US", "UK", "NEPAL"))
        assertEquals(regionsSignature(config), regionsSignature(defaults))
        assertNotEquals(regionsSignature(config), regionsSignature(config.copy(liveRegions = listOf("US"))))
        assertEquals("UK,US", regionsSignature(config.copy(liveRegions = listOf("UK", "US"))))
    }

    @Test
    fun `changing the regions needs no rebuild and clears nothing`() {
        val changed = config.copy(liveRegions = listOf("CA"))
        assertFalse(needsRebuild(config, changed))
        assertFalse(accountChanged(config, changed))
        assertFalse(shouldClearLiveSaves(config, changed))
    }

    @Test
    fun `saving the form keeps the regions chosen since it was filled in`() {
        val draft = config.copy(wyzieKey = " w ")
        val saved = config.copy(liveRegions = listOf("CA"))
        assertEquals(config.copy(wyzieKey = "w", liveRegions = listOf("CA")), draftToSave(draft, saved))
    }

    @Test
    fun `secrets are masked`() {
        assertEquals("", mask("", showEnds = true))
        assertEquals("••••••••••", mask("hunter2", showEnds = false))
        assertEquals("••••••••••", mask("short-key", showEnds = true))
        assertEquals("0123••••••••••••cdef", mask("0123456789abcdef", showEnds = true))
    }

    @Test
    fun `languages cycle and an unknown code starts over`() {
        assertEquals("es", nextLanguage("en"))
        assertEquals("en", nextLanguage("zh"))
        assertEquals("en", nextLanguage("xx"))
        assertEquals("French", languageName("fr"))
    }

    @Test
    fun updateLibraryLabel_followsState() {
        assertEquals("Update library", updateLibraryLabel(RefreshState.Idle))
        assertEquals("Refreshing…", updateLibraryLabel(RefreshState.Refreshing))
        assertEquals("Update library", updateLibraryLabel(RefreshState.Done(1L)))
        assertEquals("Update library", updateLibraryLabel(RefreshState.Failed))
    }

    @Test
    fun `max quality cycles from highest down and back`() {
        assertEquals("1080p", nextQuality(null))
        assertEquals("720p", nextQuality("1080p"))
        assertEquals("SD", nextQuality("720p"))
        assertEquals(null, nextQuality("SD"))
        assertEquals(null, nextQuality("480p"))
    }

    @Test
    fun `max quality labels`() {
        assertEquals("Highest", qualityLabel(null))
        assertEquals("1080p", qualityLabel("1080p"))
        assertEquals("720p", qualityLabel("720p"))
        assertEquals("SD", qualityLabel("SD"))
        assertEquals("Highest", qualityLabel("480p"))
    }

    @Test
    fun `saving a max quality keeps what was cached`() {
        val capped = draftToSave(config.copy(maxQuality = "720p"), config)

        assertEquals("720p", capped.maxQuality)
        assertFalse(needsRebuild(config, capped))
        assertFalse(accountChanged(config, capped))
        assertFalse(serverChanged(config, capped))
    }
}
