package com.nickesh.streamapp.companion

import com.nickesh.streamapp.config.AppConfig
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import java.net.Inet4Address
import java.net.NetworkInterface

private const val MAX_BODY = 8 * 1024

/** First up, non-loopback, site-local IPv4 address, or null when there is no LAN. */
internal fun lanAddress(): String? = runCatching {
    NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }
        .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
        ?.hostAddress
}.getOrNull()

/**
 * The phone's way in, for as long as the Setup or Settings screen keeps it running. Port 0 lets the
 * OS pick a free one, so it cannot collide with another app's server, TV Launcher's included.
 * Bodies and queries carry secrets and are never logged.
 */
internal class CompanionServer(
    private val token: String,
    private val current: () -> AppConfig,
    /** Called on a server thread, after the reply has been sent. */
    private val onSave: (AppConfig) -> Unit,
) : NanoHTTPD(0) {

    /** Returns the port bound. */
    fun open(): Int {
        start(SOCKET_READ_TIMEOUT, true)
        return listeningPort
    }

    @Suppress("DEPRECATION") // parms: the query is all that is read from it
    override fun serve(session: IHTTPSession): Response {
        val given = session.parms["t"]
        val post = session.method == Method.POST
        // Nobody without the token gets their body read.
        val body = if (post && tokenMatches(token, given)) {
            val type = session.headers["content-type"].orEmpty()
            if (!type.startsWith("application/x-www-form-urlencoded")) return response(Reply(400))
            val length = session.headers["content-length"]?.toIntOrNull()
            if (length == null || length < 0) return response(Reply(400))
            if (length > MAX_BODY) return response(Reply(413))
            // Not parseBody, which writes a larger body to a temp file.
            read(session, length) ?: return response(Reply(400))
        } else {
            ""
        }
        val reply = reply(session.method.name, session.uri, given, token, body, current())
        return response(reply)
    }

    private fun read(session: IHTTPSession, length: Int): String? {
        val bytes = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = session.inputStream.read(bytes, read, length - read)
            if (n < 0) return null
            read += n
        }
        return String(bytes, Charsets.UTF_8)
    }

    private fun response(reply: Reply): Response {
        val bytes = reply.html.toByteArray()
        // Saving may replace the screen, which stops this server and would cut the reply off. NanoHTTPD
        // closes the data once it has been sent, so the save waits for that.
        val data = object : ByteArrayInputStream(bytes) {
            private var pending = reply.save
            override fun close() {
                pending?.let(onSave)
                pending = null
            }
        }
        val status = when (reply.status) {
            200 -> Response.Status.OK
            400 -> Response.Status.BAD_REQUEST
            413 -> Response.Status.PAYLOAD_TOO_LARGE
            else -> Response.Status.NOT_FOUND
        }
        return newFixedLengthResponse(status, "text/html; charset=utf-8", data, bytes.size.toLong()).apply {
            addHeader("Cache-Control", "no-store")
            // The token is in the address.
            addHeader("Referrer-Policy", "no-referrer")
            // A refused request's body is unread; it must not be taken for the next request.
            if (status != Response.Status.OK) closeConnection(true)
        }
    }
}
