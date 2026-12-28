package com.nickesh.streamapp.config

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.nickesh.streamapp.BuildConfig
import java.io.CharConversionException
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

private const val PREFS_FILE = "app_config"
private const val PREFS_KEY = "config"

/** The one saved value. Any call may throw. */
internal interface ConfigBacking {
    /** Null only when nothing has been saved; a value that cannot be read throws. */
    fun read(): String?
    fun write(value: String)
    /** Throws away storage that can no longer be opened or encrypted. */
    fun reset()
}

/** Loading and saving, apart from Android so it can be tested. Never throws. */
internal class ConfigStore(private val backing: ConfigBacking) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * The saved config, or [seed] (which is then saved) when there is none. A config that exists
     * but cannot be read comes back empty and is left as it is.
     */
    fun load(seed: AppConfig): AppConfig {
        // Exceptions are not logged: a parse error quotes the text, password included.
        return try {
            val saved = backing.read()
            if (saved != null) {
                json.decodeFromString(AppConfig.serializer(), saved)
            } else {
                save(seed)
                seed
            }
        } catch (_: Exception) {
            AppConfig()
        }
    }

    fun save(config: AppConfig) {
        val value = json.encodeToString(AppConfig.serializer(), config)
        try {
            backing.write(value)
        } catch (e: Exception) {
            // Anything else, such as a full disk, may pass: keep what is stored.
            if (e !is GeneralSecurityException && e !is SecurityException) return
            // A lost keystore key would otherwise block every save.
            try {
                backing.reset()
                backing.write(value)
            } catch (_: Exception) {
                // Nothing left to try; the config lasts until the process ends.
            }
        }
    }
}

/**
 * Marks a corrupt keyset, which Tink reports as an [IOException], as the security failure it is.
 * Matched by name because Tink is not on the compile classpath.
 */
internal fun openFailure(error: IOException): Exception =
    if (error is CharConversionException || error.javaClass.simpleName == "InvalidProtocolBufferException") {
        GeneralSecurityException("Corrupt keyset", error)
    } else {
        error
    }

/** Opened on first use, and again after a failure. */
private class EncryptedBacking(private val context: Context) : ConfigBacking {
    private var opened: SharedPreferences? = null

    private fun prefs(): SharedPreferences = opened ?: open().also { opened = it }

    private fun open(): SharedPreferences = try {
        EncryptedSharedPreferences.create(
            context,
            PREFS_FILE,
            MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (e: IOException) {
        throw openFailure(e)
    }

    override fun read(): String? = prefs().getString(PREFS_KEY, null)

    override fun write(value: String) {
        check(prefs().edit().putString(PREFS_KEY, value).commit()) { "Config was not written" }
    }

    override fun reset() {
        opened = null
        context.deleteSharedPreferences(PREFS_FILE)
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            .deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
    }
}

/** The app's config. Call [init] before anything reads it. */
object Config {
    private val state = MutableStateFlow(AppConfig())
    private var store: ConfigStore? = null

    val flow: StateFlow<AppConfig> = state.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (store != null) return
        val opened = ConfigStore(EncryptedBacking(context.applicationContext))
        // Carries the keys compiled into an existing install over to the store.
        state.value = opened.load(
            AppConfig(
                xtreamHost = BuildConfig.XTREAM_HOST,
                xtreamUser = BuildConfig.XTREAM_USER,
                xtreamPass = BuildConfig.XTREAM_PASS,
                tmdbKey = BuildConfig.TMDB_KEY,
            ),
        )
        store = opened
    }

    fun current(): AppConfig = state.value

    @Synchronized
    fun update(config: AppConfig) {
        store?.save(config)
        state.value = config
    }
}
