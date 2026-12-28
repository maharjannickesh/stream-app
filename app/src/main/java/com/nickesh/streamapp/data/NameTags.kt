package com.nickesh.streamapp.data

/** Reads the tags IPTV providers pack into names, e.g. "EN - Dune (2021) 4K". */
object NameTags {
    private fun token(pattern: String) =
        Regex("""(?<![\p{L}\p{N}])(?:$pattern)(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)

    // Best first: a name carrying two tags gets the higher one.
    private val qualities = listOf(
        "4K" to token("4K|UHD|2160p?"),
        "1080p" to token("FHD|1080p?"),
        "720p" to token("HD|720p?"),
        "SD" to token("SD|480p?"),
    )

    private val languagePrefix = Regex("""^\s*([A-Za-z]{2})(?:\s+-\s+|\s*\|\s*)""")
    private val emptyBrackets = Regex("""\(\s*\)|\[\s*]""")
    private val trailingYear = Regex("""\((\d{4})\)$""")
    private val spaces = Regex("""\s+""")

    fun quality(rawName: String): String? =
        qualities.firstOrNull { (_, regex) -> regex.containsMatchIn(rawName) }?.first

    fun language(rawName: String): String? = languageMatch(rawName)?.groupValues?.get(1)?.uppercase()

    fun cleanTitle(rawName: String): String {
        val title = trailingYear.replace(untagged(rawName), "").trimSeparators()
        return title.ifEmpty { rawName.trim() }
    }

    /** The `(YYYY)` that ends the name once its other tags are gone. */
    internal fun year(rawName: String): String? =
        trailingYear.find(untagged(rawName))?.groupValues?.get(1)

    /** "HD - Heat" is shaped like a language prefix but is a quality tag. */
    private fun languageMatch(rawName: String): MatchResult? =
        languagePrefix.find(rawName)?.takeIf { quality(it.groupValues[1]) == null }

    /** The name without its language prefix and quality tokens. */
    private fun untagged(rawName: String): String {
        var name = languageMatch(rawName)?.let { rawName.substring(it.range.last + 1) } ?: rawName
        qualities.forEach { (_, regex) -> name = regex.replace(name, "") }
        return name.replace(emptyBrackets, "").replace(spaces, " ").trimSeparators()
    }

    private fun String.trimSeparators() = trim { it.isWhitespace() || it == '-' || it == '|' }
}
