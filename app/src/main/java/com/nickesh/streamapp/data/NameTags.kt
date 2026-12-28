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

    // ISO 639-1 plus provider variants. Other two-letter openings ("Up - ", "Mr - ") are title words.
    private val languageCodes = (
        "EN HI NE IN FR ES DE IT PT AR RU TR NL PL SV NO DA FI " +
            "EL HE FA UR BN TA TE ML KN PA ZH JA KO TH VI ID MS"
        ).split(" ").toSet()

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

    /** [cleanTitle] without the prefix removal, for names whose "language code" is a title word. */
    internal fun titleKeepingPrefix(rawName: String): String =
        trailingYear.replace(withoutQuality(rawName), "").trimSeparators()

    /** The `(YYYY)` that ends the name once its other tags are gone. */
    internal fun year(rawName: String): String? =
        trailingYear.find(untagged(rawName))?.groupValues?.get(1)

    private fun languageMatch(rawName: String): MatchResult? =
        languagePrefix.find(rawName)?.takeIf { it.groupValues[1].uppercase() in languageCodes }

    /** The name without its language prefix and quality tokens. */
    private fun untagged(rawName: String): String {
        val name = languageMatch(rawName)?.let { rawName.substring(it.range.last + 1) } ?: rawName
        return withoutQuality(name)
    }

    private fun withoutQuality(taggedName: String): String {
        var name = taggedName
        qualities.forEach { (_, regex) -> name = regex.replace(name, "") }
        return name.replace(emptyBrackets, "").replace(spaces, " ").trimSeparators()
    }

    private fun String.trimSeparators() = trim { it.isWhitespace() || it == '-' || it == '|' }
}
