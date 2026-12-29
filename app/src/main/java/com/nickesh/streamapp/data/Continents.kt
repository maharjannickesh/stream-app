package com.nickesh.streamapp.data

/** What the countries are grouped under. */
enum class Continent(val display: String, val glyph: String) {
    AFRICA("Africa", "🌍"),
    AMERICAS("Americas", "🌎"),
    ASIA("Asia", "🌏"),
    EUROPE("Europe", "🏰"),
    MIDDLE_EAST("Middle East", "🕌"),
    OCEANIA("Oceania", "🏝️"),
    OTHER("Other", "🌐"),
}

// The order the continents are listed in.
private val ORDER = listOf(
    Continent.AMERICAS,
    Continent.EUROPE,
    Continent.ASIA,
    Continent.MIDDLE_EAST,
    Continent.AFRICA,
    Continent.OCEANIA,
    Continent.OTHER,
)

// Every ISO 3166-1 alpha-2 code. The uninhabited ones are left to OTHER.
private val isoCodes = mapOf(
    Continent.AFRICA to
        "AO BF BI BJ BW CD CF CG CI CM CV DJ DZ EG EH ER ET GA GH GM GN GQ GW IO KE KM LR LS LY " +
        "MA MG ML MR MU MW MZ NA NE NG RE RW SC SD SH SL SN SO SS ST SZ TD TG TN TZ UG YT ZA ZM ZW",
    Continent.AMERICAS to
        "AG AI AR AW BB BL BM BO BQ BR BS BZ CA CL CO CR CU CW DM DO EC FK GD GF GL GP GT GY HN HT " +
        "JM KN KY LC MF MQ MS MX NI PA PE PM PR PY SR SV SX TC TT US UY VC VE VG VI",
    Continent.ASIA to
        "AF AM AZ BD BN BT CC CN CX GE HK ID IN JP KG KH KP KR KZ LA LK MM MN MO MV MY NP PH PK " +
        "SG TH TJ TL TM TW UZ VN",
    Continent.EUROPE to
        "AD AL AT AX BA BE BG BY CH CY CZ DE DK EE ES FI FO FR GB GG GI GR HR HU IE IM IS IT JE " +
        "LI LT LU LV MC MD ME MK MT NL NO PL PT RO RS RU SE SI SJ SK SM TR UA VA",
    Continent.MIDDLE_EAST to "AE BH IL IQ IR JO KW LB OM PS QA SA SY YE",
    Continent.OCEANIA to "AS AU CK FJ FM GU KI MH MP NC NF NR NU NZ PF PG PN PW SB TK TO TV UM VU WF WS",
)

// Codes the provider uses that ISO does not have, or uses for a place other than ISO's, going by
// what is in their categories. These win over the ISO table.
private val providerCodes = mapOf(
    "UK" to Continent.EUROPE,
    "NEPAL" to Continent.ASIA,
    "ASIA" to Continent.ASIA,
    "OTHER" to Continent.OTHER,
    "AFR" to Continent.AFRICA,
    "KU" to Continent.MIDDLE_EAST, // Kurdish
    "AG" to Continent.ASIA, // Afghanistan
    "BH" to Continent.EUROPE, // Bosnia
    "TN" to Continent.ASIA, // Taiwan
    "CG" to Continent.EUROPE, // Montenegro
    "SR" to Continent.EUROPE, // Serbia
    "SU" to Continent.AMERICAS, // Suriname
    "LA" to Continent.AMERICAS, // Latin America
    "MA" to Continent.OTHER, // Malaysia and Malta together
)

private val byCode: Map<String, Continent> =
    isoCodes.flatMap { (continent, codes) -> codes.split(' ').map { it to continent } }.toMap() +
        providerCodes

/** Where a region's code belongs; OTHER for what is no one country, or is unknown. */
fun continentOf(code: String): Continent = byCode[code] ?: Continent.OTHER

/** The continents that have a region, each with its regions in the order given. */
fun groupByContinent(regions: List<Region>): List<Pair<Continent, List<Region>>> {
    val found = regions.groupBy { continentOf(it.code) }
    return ORDER.mapNotNull { continent -> found[continent]?.let { continent to it } }
}
