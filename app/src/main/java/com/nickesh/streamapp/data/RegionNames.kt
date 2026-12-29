package com.nickesh.streamapp.data

/** What to call a region. */
object RegionNames {
    private val names = mapOf(
        "US" to "United States", "UK" to "United Kingdom", "NEPAL" to "Nepal", "CA" to "Canada",
        "AR" to "Argentina", "ES" to "Spain", "DE" to "Germany", "FR" to "France",
        "NL" to "Netherlands", "SE" to "Sweden", "IT" to "Italy", "TR" to "Turkey",
        "PL" to "Poland", "AL" to "Albania", "DK" to "Denmark", "GR" to "Greece",
        "NO" to "Norway", "PT" to "Portugal", "BE" to "Belgium", "ASIA" to "Asia",
        "OTHER" to "Other",
    )

    /** A region with no entry goes by its code. */
    fun of(code: String): String = names[code] ?: code
}
