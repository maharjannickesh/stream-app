package com.nickesh.streamapp.companion

import com.nickesh.streamapp.config.AppConfig
import com.nickesh.streamapp.ui.settings.Languages
import com.nickesh.streamapp.ui.settings.languageName
import com.nickesh.streamapp.ui.settings.normalized
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom

// What the phone companion answers, apart from the server so it can be tested.
// Requests and replies carry secrets: nothing here is logged.

/** [save] is what to store once the reply has gone out. */
internal class Reply(val status: Int, val html: String = "", val save: AppConfig? = null)

internal fun newToken(): String =
    ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

internal fun tokenMatches(expected: String, given: String?): Boolean =
    expected.isNotEmpty() && given != null &&
        MessageDigest.isEqual(expected.toByteArray(), given.toByteArray())

internal fun companionUrl(host: String, port: Int, token: String): String =
    "http://$host:$port/?t=$token"

/** Anything without the token, or anywhere else, is a bare 404. */
internal fun reply(
    method: String,
    path: String,
    givenToken: String?,
    token: String,
    body: String,
    current: AppConfig,
): Reply {
    if (!tokenMatches(token, givenToken)) return Reply(404)
    return when {
        method == "GET" && path == "/" -> Reply(200, formHtml(current, token))
        method == "POST" && path == "/save" -> save(current, token, body)
        else -> Reply(404)
    }
}

private fun save(current: AppConfig, token: String, body: String): Reply {
    val fields = try {
        parseForm(body)
    } catch (_: IllegalArgumentException) { // a broken % escape
        return Reply(400)
    }
    val config = applyForm(current, fields)
    return if (config.isConfigured) {
        Reply(200, page("<p class=\"ok\">Saved ✓</p><p>Check your TV. You can close this page.</p>"), config)
    } else {
        val message = "Fill in the server URL, username, password and TMDB key."
        Reply(200, formHtml(current, token, message))
    }
}

internal fun parseForm(body: String): Map<String, String> =
    body.split('&').filter { it.isNotEmpty() }.associate { pair ->
        URLDecoder.decode(pair.substringBefore('='), "UTF-8") to
            URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
    }

/** A blank field keeps what is saved, since the secret ones are always served blank. */
internal fun applyForm(current: AppConfig, fields: Map<String, String>): AppConfig {
    fun field(name: String, old: String) = fields[name]?.takeIf { it.isNotBlank() } ?: old
    return current.copy(
        xtreamHost = field("host", current.xtreamHost),
        xtreamUser = field("user", current.xtreamUser),
        xtreamPass = field("pass", current.xtreamPass),
        tmdbKey = field("tmdb", current.tmdbKey),
        wyzieKey = field("wyzie", current.wyzieKey),
        subtitleLang = fields["lang"]?.takeIf { it in Languages } ?: current.subtitleLang,
    ).normalized()
}

/** The form. Only the server, username and language are filled in: it goes out over the LAN. */
internal fun formHtml(config: AppConfig, token: String, message: String? = null): String {
    // An address with a login or a query in it is as secret as the password.
    val host = config.xtreamHost.takeUnless { '@' in it || '?' in it }.orEmpty()
    fun input(name: String, label: String, saved: String, shown: String = "", type: String = "password",
              required: Boolean = true): String {
        val hint = if (saved.isNotEmpty() && shown.isEmpty()) "Saved — leave blank to keep" else ""
        val must = if (required && saved.isEmpty()) " required" else ""
        return "<label>$label<input name=\"$name\" type=\"$type\" value=\"${escape(shown)}\" " +
            "placeholder=\"$hint\" autocomplete=\"off\" autocapitalize=\"none\" autocorrect=\"off\" " +
            "spellcheck=\"false\"$must></label>"
    }
    val languages = Languages.joinToString("") {
        val selected = if (it == config.subtitleLang) " selected" else ""
        "<option value=\"$it\"$selected>${escape(languageName(it))}</option>"
    }
    return page(
        (message?.let { "<p class=\"error\">${escape(it)}</p>" } ?: "") +
            "<form method=\"post\" action=\"/save?t=${escape(token)}\">" +
            "<h2>Account · IPTV (Xtream)</h2>" +
            input("host", "Server URL", config.xtreamHost, host, "text") +
            input("user", "Username", config.xtreamUser, config.xtreamUser, "text") +
            input("pass", "Password", config.xtreamPass) +
            "<h2>Artwork &amp; info</h2>" +
            input("tmdb", "TMDB API key", config.tmdbKey) +
            "<h2>Subtitles · Wyzie</h2>" +
            input("wyzie", "Wyzie API key", config.wyzieKey, required = false) +
            "<label>Default language<select name=\"lang\">$languages</select></label>" +
            "<button type=\"submit\">Save to TV</button></form>",
    )
}

private fun escape(text: String): String = text
    .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    .replace("\"", "&quot;").replace("'", "&#39;")

// The app's tokens, in CSS.
private fun page(content: String): String =
    "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">" +
        "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
        "<title>TV setup</title><style>" +
        "body{margin:0 auto;max-width:460px;padding:20px;background:#0A0C11;color:#F2F4F8;" +
        "font-family:system-ui,sans-serif}" +
        "h2{margin:24px 0 8px;font-size:13px;letter-spacing:2px;text-transform:uppercase;color:#9AA3B2}" +
        "label{display:block;margin-bottom:12px;color:#9AA3B2;font-size:14px}" +
        "input,select{display:block;box-sizing:border-box;width:100%;margin-top:4px;padding:12px;" +
        "font-size:16px;color:#F2F4F8;background:#12151C;border:1px solid #2b303b;border-radius:12px}" +
        "button{width:100%;margin-top:14px;padding:14px;font-size:17px;font-weight:600;border:0;" +
        "border-radius:28px;background:#E8ECF2;color:#0A0C11}" +
        ".ok{color:#8FD89F;font-size:24px;font-weight:600}.error{font-weight:600}" +
        "</style></head><body><h1>TV setup</h1>$content</body></html>"
