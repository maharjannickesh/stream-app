package com.nickesh.streamapp.config

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppConfigTest {
    private val full = AppConfig("http://host", "user", "pass", "tmdb", "wyzie", "ne")

    @Test
    fun isConfigured_allRequiredPresent_true() {
        assertTrue(full.isConfigured)
    }

    @Test
    fun isConfigured_wyzieKeyAndLanguageNotRequired() {
        assertTrue(full.copy(wyzieKey = "", subtitleLang = "").isConfigured)
    }

    @Test
    fun isConfigured_anyRequiredBlank_false() {
        assertFalse(full.copy(xtreamHost = "").isConfigured)
        assertFalse(full.copy(xtreamUser = " ").isConfigured)
        assertFalse(full.copy(xtreamPass = "").isConfigured)
        assertFalse(full.copy(tmdbKey = "\t").isConfigured)
    }

    @Test
    fun defaults_areUnconfiguredAndEnglish() {
        assertFalse(AppConfig().isConfigured)
        assertEquals("en", AppConfig().subtitleLang)
    }

    @Test
    fun toString_redactsSecrets() {
        val secret = AppConfig("http://host", "user", "s3cretPass", "s3cretTmdb", "s3cretWyzie")

        assertFalse(secret.toString().contains("s3cret"))
        assertTrue(secret.toString().contains("xtreamPass=••••"))
        assertTrue(AppConfig().toString().contains("xtreamPass=,"))
    }

    @Test
    fun json_roundTrips() {
        val json = Json.encodeToString(AppConfig.serializer(), full)

        assertEquals(full, Json.decodeFromString(AppConfig.serializer(), json))
    }

    @Test
    fun liveRegions_defaultsToEmpty_forConfigsStoredBeforeIt() {
        val stored = """{"xtreamHost":"h"}"""

        assertEquals(emptyList<String>(), Json.decodeFromString(AppConfig.serializer(), stored).liveRegions)
    }

    @Test
    fun liveRegions_roundTrip_andShowInToString() {
        val config = full.copy(liveRegions = listOf("US", "NEPAL"))
        val json = Json.encodeToString(AppConfig.serializer(), config)

        assertEquals(config, Json.decodeFromString(AppConfig.serializer(), json))
        assertTrue(config.toString().contains("liveRegions=[US, NEPAL]"))
    }

    @Test
    fun maxQuality_defaultsToNull_forConfigsStoredBeforeIt() {
        val stored = """{"xtreamHost":"h"}"""

        assertEquals(null, Json.decodeFromString(AppConfig.serializer(), stored).maxQuality)
    }

    @Test
    fun maxQuality_roundTrips_andShowsInToString() {
        val config = full.copy(maxQuality = "720p")
        val json = Json.encodeToString(AppConfig.serializer(), config)

        assertEquals(config, Json.decodeFromString(AppConfig.serializer(), json))
        assertTrue(config.toString().contains("maxQuality=720p"))
    }
}
