package com.nickesh.streamapp.companion

import com.nickesh.streamapp.config.AppConfig
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Over loopback: the port, and what only the real server can get wrong. */
class CompanionServerTest {
    private val http = OkHttpClient()
    private val config = AppConfig("http://tv.example", "alice", "pass", "tmdb")
    private val saves = mutableListOf<AppConfig>()
    private val servers = mutableListOf<CompanionServer>()

    private fun server(onSave: (AppConfig) -> Unit = { saves += it }) =
        CompanionServer("tok", { config }, onSave).also { servers += it }

    @After
    fun stop() = servers.forEach { it.stop() }

    private fun url(port: Int, path: String) = "http://127.0.0.1:$port$path"

    @Test
    fun `each server gets its own free port`() {
        val first = server().open()
        val second = server().open()

        assertTrue(first > 0)
        assertNotEquals(first, second)
    }

    @Test
    fun `the reply arrives even when saving stops the server`() {
        lateinit var server: CompanionServer
        server = server {
            saves += it
            server.stop()
        }
        val port = server.open()
        val request = Request.Builder().url(url(port, "/save?t=tok"))
            .post(FormBody.Builder().add("user", "bob").build()).build()

        http.newCall(request).execute().use {
            assertEquals(200, it.code)
            assertTrue(it.body!!.string().contains("Saved"))
        }
        // The save runs on the server thread, after the reply is out.
        val deadline = System.currentTimeMillis() + 2000
        while (saves.isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertEquals(listOf(config.copy(xtreamUser = "bob")), saves)
    }

    @Test
    fun `an oversized or non-form post is refused`() {
        val port = server().open()
        fun post(body: String) = Request.Builder().url(url(port, "/save?t=tok"))
            .post(body.toRequestBody()).build()

        // No form content type.
        http.newCall(post("user=bob")).execute().use { assertEquals(400, it.code) }
        val big = Request.Builder().url(url(port, "/save?t=tok"))
            .post(FormBody.Builder().add("user", "x".repeat(20_000)).build()).build()
        http.newCall(big).execute().use { assertEquals(413, it.code) }
        assertTrue(saves.isEmpty())
    }
}
