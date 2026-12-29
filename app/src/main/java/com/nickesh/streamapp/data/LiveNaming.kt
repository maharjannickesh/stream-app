package com.nickesh.streamapp.data

/** The regions shown until the user picks their own. */
val DEFAULT_LIVE_REGIONS = listOf("US", "UK", "NEPAL")

/** Reads what providers pack into live names, e.g. "UK| SKY CINEMA ᴴᴰ/ᴿᴬᵂ". */
object LiveNaming {
    private const val REGIONAL_INDICATOR_A = 0x1F1E6

    private val prefixed = Regex("""^\s*([^|:]{1,12}?)\s*[|:]\s*(.*)$""")

    // Superscript digits and modifier letters, the symbols used as ornaments, and the invisible
    // variation selectors that trail emoji.
    private val decoration = Regex(
        """[\u00B2\u00B3\u00B9\u02B0-\u02FF\u1D2C-\u1D6A\u1D9B-\u1DBF\u2070-\u209F\u2C7C\u2C7D""" +
            """☼◉●•▶▼⚽⎋\uFE00-\uFE0F\x{E0100}-\x{E01EF}]""",
    )
    private val codecWords = Regex(
        """(?<![\p{L}\p{N}])(?:HD|RAW|HEVC|FHD|UHD|4K|8K|VIP|60FPS)(?![\p{L}\p{N}])""",
        RegexOption.IGNORE_CASE,
    )
    private val emptyBrackets = Regex("""\(\s*\)|\[\s*]""")

    // What "HD/RAW" leaves behind. A slash between two words, as in "24/7", stays.
    private val looseSlashes = Regex("""(?<![\p{L}\p{N}+])/+|/+(?![\p{L}\p{N}])""")
    private val spaces = Regex("""\s+""")
    private val separatorMarks = Regex("""[#•◉●☼*=_\-\s]""")

    // In this order: the first bucket with a keyword in the name wins.
    private val contentTypes = listOf(
        // Short league names count only as whole words, except in a pay-per-view name.
        "Sports" to "sport|football|soccer|golf|tennis|rugby|formula 1|uefa|ncaa|espn|ufc|racing|" +
            """\b(?:f1|mls|nhl|mlb|nfl|nba)\b|""" +
            "^(?=.*ppv).*(?:mls|nhl|mlb|nfl|nba|league)",
        "News" to "news",
        "Kids" to "kids|cartoon|disney jr|nick",
        "Documentary" to "document|discovery|history|nat geo|geographic",
        "Music" to "music|mtv|vevo",
        "Movies" to "cinema|movie|film",
        "Entertainment" to "entertain|comedy|drama|lifestyle",
    ).map { (type, keywords) -> type to Regex(keywords, RegexOption.IGNORE_CASE) }

    /** Splits a category name into its upper-cased region prefix and the rest. */
    fun region(rawName: String): Pair<String, String> {
        val match = prefixed.find(rawName) ?: return "OTHER" to rawName.trim()
        val prefix = match.groupValues[1].uppercase()
        val rest = match.groupValues[2].trim()
        return if (prefix == "ASIA" && rest.startsWith("NEPAL", ignoreCase = true)) {
            "NEPAL" to "NEPAL"
        } else {
            prefix to rest
        }
    }

    fun clean(rest: String): String =
        rest.replace(decoration, "")
            .replace(codecWords, "")
            .replace(emptyBrackets, "")
            .replace(looseSlashes, "")
            .replace(spaces, " ")
            .trim { it.isWhitespace() || it == '-' || it == '|' || it == ':' }

    fun contentType(cleanRest: String): String =
        contentTypes.firstOrNull { (_, keywords) -> keywords.containsMatchIn(cleanRest) }?.first
            ?: "General"

    /** A heading row in a channel list ("## NEPAL ##"), not a channel. */
    fun isSeparator(name: String): Boolean {
        val trimmed = name.trim()
        return trimmed.replace(separatorMarks, "").isEmpty() ||
            trimmed.startsWith("#####") ||
            (trimmed.startsWith("##") && trimmed.endsWith("##"))
    }

    /** The provider's flag for the code, else the ISO flag of a two-letter code, else a globe. */
    fun flag(region: String): String = PROVIDER_FLAG_OVERRIDES[region]
        ?: if (region.length == 2 && region.all { it in 'A'..'Z' }) {
            region.map { String(Character.toChars(REGIONAL_INDICATOR_A + (it - 'A'))) }
                .joinToString("")
        } else {
            "🌐"
        }
}
