package com.nickesh.streamapp.data

/** Shown once a phrase has been taken; it says nothing about what changed. */
const val GATE_CONFIRMATION = "Preferences updated"

enum class AdultToggle { REVEAL, HIDE }

/** Which provider names are hidden, and what typed into search shows or hides them. */
object AdultFilter {
    private val general = Regex(
        """(^|[^a-z])(sex|sexy|sexo|sesso|seks|sexe|porn|adult|erotic|erotik|erotique|nude|nudist|naked|topless|stripper|striptease|strip\s*club|fetish|kink|taboo|voyeur|swinger|orgy|orgasm|escort|hooker|boobs|tits|pussy|horny|onlyfans|18\+|21\+|hardcore|playboy|penthouse|hustler)([^a-z]|$)""",
        RegexOption.IGNORE_CASE,
    )
    private val explicit = Regex(
        """(^|[^a-z])(xxx|pr0n|hentai|creampie|blowjob|cumshot|handjob|gangbang|bukkake|deepthroat|fisting|footjob|titjob|rimjob|squirting|brazzers|dorcel|evilangel|bangbros|naughty\s*america|realitykings|mofos|twistys|sextreme|dogfart|pornhub|xhamster|redtube|youporn|hustler\s*tv|playboy\s*tv|penthouse\s*tv|vivid\s*tv|private\s*tv|redlight|camgirl|chaturbate|camsoda|hardcore\s*(sex|porn)|softcore|porno|anal\s|anal$|bdsm|bondage\s*porn|fetish\s*(porn|model))([^a-z]|$)""",
        RegexOption.IGNORE_CASE,
    )
    private val regionPrefix = Regex("""^[A-Za-z0-9+\-]{1,6}\s*-\s*xxx\b""", RegexOption.IGNORE_CASE)

    private val spaces = Regex("""\s+""")

    fun isAdult(name: String): Boolean =
        listOf(general, explicit, regionPrefix).any { it.containsMatchIn(name) }

    /** Only the whole phrase counts, so that a longer search is still a search. */
    fun matchPhrase(query: String): AdultToggle? =
        when (query.trim().replace(spaces, " ").lowercase()) {
            "i love boobies" -> AdultToggle.REVEAL
            "i hate boobies" -> AdultToggle.HIDE
            else -> null
        }
}
