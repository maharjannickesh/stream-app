package com.nickesh.streamapp.ui.settings

import com.nickesh.streamapp.config.AppConfig
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

internal data class ConnectionResult(val ok: Boolean, val message: String)

private val Rejected = ConnectionResult(false, "Failed: username or password rejected")
private val Unreachable = ConnectionResult(false, "Failed: can't reach the server")
private val NotXtream = ConnectionResult(false, "Failed: unexpected reply from the server")

/**
 * Signs in to the provider with [config]. A request with no action is the account check; a wrong
 * password can still answer 200, so the reply is read. Messages never carry the URL or the reply.
 */
internal suspend fun testConnection(http: OkHttpClient, config: AppConfig): ConnectionResult =
    withContext(Dispatchers.IO) {
        val url = "${config.xtreamHost.trimEnd('/')}/player_api.php".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("username", config.xtreamUser)
            ?.addQueryParameter("password", config.xtreamPass)
            ?.build()
            ?: return@withContext ConnectionResult(false, "Failed: the server URL is not valid")
        try {
            http.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
                .newCall(Request.Builder().url(url).build()).execute().use { response ->
                    when {
                        response.code == 401 || response.code == 403 -> Rejected
                        !response.isSuccessful ->
                            ConnectionResult(false, "Failed: server error ${response.code}")
                        else -> read(response.body!!.string())
                    }
                }
        } catch (_: IOException) {
            Unreachable
        }
    }

private fun read(body: String): ConnectionResult {
    val info = try {
        (Json.parseToJsonElement(body) as? JsonObject)?.get("user_info") as? JsonObject
    } catch (_: IllegalArgumentException) { // includes SerializationException
        null
    } ?: return NotXtream
    fun text(key: String) = (info[key] as? JsonPrimitive)?.contentOrNull
    if (text("auth") != "1") return Rejected
    val status = text("status")
    return if (status == null || status.equals("Active", ignoreCase = true)) {
        ConnectionResult(true, "Provider connected")
    } else {
        ConnectionResult(false, "Failed: account is ${status.lowercase()}")
    }
}
