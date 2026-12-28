package com.nickesh.streamapp.ui.settings

import com.nickesh.streamapp.config.AppConfig
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionTestTest {
    private fun answer(response: MockResponse): ConnectionResult = MockWebServer().use { server ->
        server.enqueue(response)
        val config = AppConfig(server.url("/").toString(), "user", "s3cret", "tmdb")
        runBlocking { testConnection(OkHttpClient(), config) }
    }

    private fun body(text: String) = answer(MockResponse().setBody(text))

    @Test
    fun `an active account connects`() {
        assertTrue(body("""{"user_info":{"auth":1,"status":"Active"}}""").ok)
    }

    @Test
    fun `a refused password fails even with a 200`() {
        assertFalse(body("""{"user_info":{"auth":0}}""").ok)
        assertFalse(answer(MockResponse().setResponseCode(403)).ok)
    }

    @Test
    fun `an expired account fails`() {
        val result = body("""{"user_info":{"auth":1,"status":"Expired"}}""")

        assertEquals("Failed: account is expired", result.message)
    }

    @Test
    fun `a reply that is not Xtream fails without quoting it`() {
        val result = body("<html>s3cret</html>")

        assertFalse(result.ok)
        assertFalse("s3cret" in result.message)
    }

    @Test
    fun `an address that is not a URL fails`() {
        val result = runBlocking { testConnection(OkHttpClient(), AppConfig("nonsense", "u", "p", "t")) }

        assertFalse(result.ok)
    }
}
