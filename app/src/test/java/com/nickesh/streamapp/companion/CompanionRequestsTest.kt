package com.nickesh.streamapp.companion

import com.nickesh.streamapp.config.AppConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionRequestsTest {
    private val saved = AppConfig(
        "http://tv.example", "alice", "SECRET-PASS", "SECRET-TMDB", "SECRET-WYZIE", "fr",
    )

    @Test
    fun `the form pre-fills only the non-secret fields`() {
        val html = formHtml(saved, "tok")

        assertTrue(html.contains("value=\"http://tv.example\""))
        assertTrue(html.contains("value=\"alice\""))
        assertTrue(html.contains("value=\"fr\" selected"))
        assertTrue(html.contains("action=\"/save?t=tok\""))
        assertFalse(html.contains("SECRET"))
    }

    @Test
    fun `a server address that carries credentials is not pre-filled`() {
        assertFalse(formHtml(saved.copy(xtreamHost = "http://u:SECRET@tv.example"), "t").contains("SECRET"))
        assertFalse(formHtml(saved.copy(xtreamHost = "http://tv.example/get?password=SECRET"), "t").contains("SECRET"))
    }

    @Test
    fun `pre-filled values are escaped`() {
        val html = formHtml(saved.copy(xtreamUser = "\"><script>&'"), "t")

        assertTrue(html.contains("value=\"&quot;&gt;&lt;script&gt;&amp;&#39;\""))
        assertFalse(html.contains("<script>"))
    }

    @Test
    fun `only fields with nothing saved are required`() {
        assertFalse(formHtml(saved, "t").contains(" required"))
        // Server, user, password and TMDB key; never the Wyzie key.
        assertEquals(4, Regex(" required").findAll(formHtml(AppConfig(), "t")).count())
    }

    @Test
    fun `form fields are url-decoded`() {
        assertEquals(
            mapOf("host" to "http://a b", "pass" to "p&=+é", "user" to ""),
            parseForm("host=http%3A%2F%2Fa+b&pass=p%26%3D%2B%C3%A9&user="),
        )
    }

    @Test
    fun `filled fields replace the saved ones and are normalized`() {
        val merged = applyForm(
            saved,
            mapOf(
                "host" to " other.example/ ", "user" to "bob", "pass" to "new", "tmdb" to "t2",
                "wyzie" to "w2", "lang" to "de",
            ),
        )

        assertEquals(AppConfig("http://other.example", "bob", "new", "t2", "w2", "de"), merged)
    }

    @Test
    fun `blank or missing fields keep what is saved`() {
        assertEquals(saved, applyForm(saved, mapOf("host" to "", "pass" to "  ", "lang" to "xx")))
        assertEquals(saved, applyForm(saved, emptyMap()))
    }

    @Test
    fun `a phone save keeps the chosen live regions`() {
        val chosen = saved.copy(liveRegions = listOf("CA"))
        assertEquals(chosen, applyForm(chosen, emptyMap()))
    }

    @Test
    fun `only the exact token is accepted`() {
        assertTrue(tokenMatches("abc123", "abc123"))
        listOf(null, "", "abc12", "abc1234", "ABC123").forEach { assertFalse(tokenMatches("abc123", it)) }
        assertFalse(tokenMatches("", ""))
    }

    @Test
    fun `tokens are long and differ`() {
        assertTrue(newToken().matches(Regex("[0-9a-f]{32}")))
        assertNotEquals(newToken(), newToken())
    }

    @Test
    fun `the QR url carries the bound port and the token`() {
        assertEquals("http://10.0.0.3:41234/?t=abc", companionUrl("10.0.0.3", 41234, "abc"))
    }

    @Test
    fun `a wrong or missing token gets an empty 404 and saves nothing`() {
        for (token in listOf(null, "nope")) {
            for ((method, path) in listOf("GET" to "/", "POST" to "/save")) {
                val reply = reply(method, path, token, "tok", "user=mallory", saved)
                assertEquals(404, reply.status)
                assertEquals("", reply.html)
                assertNull(reply.save)
            }
        }
    }

    @Test
    fun `other paths and methods are 404`() {
        for ((method, path) in listOf("GET" to "/save", "POST" to "/", "GET" to "/x", "PUT" to "/save")) {
            assertEquals(404, reply(method, path, "tok", "tok", "", saved).status)
        }
    }

    @Test
    fun `a good post saves and answers without any secret`() {
        val reply = reply("POST", "/save", "tok", "tok", "wyzie=NEW-SECRET", saved)

        assertEquals(200, reply.status)
        assertEquals(saved.copy(wyzieKey = "NEW-SECRET"), reply.save)
        assertFalse(reply.html.contains("SECRET"))
    }

    @Test
    fun `an incomplete config is not saved`() {
        val reply = reply("POST", "/save", "tok", "tok", "user=bob", AppConfig())

        assertNull(reply.save)
        assertTrue(reply.html.contains("Fill in the server URL"))
    }

    @Test
    fun `an undecodable body saves nothing`() {
        val reply = reply("POST", "/save", "tok", "tok", "user=%zz", saved)

        assertEquals(400, reply.status)
        assertNull(reply.save)
    }
}
