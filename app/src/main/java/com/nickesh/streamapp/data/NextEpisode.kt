package com.nickesh.streamapp.data

/**
 * The episode after ([season], [number]) in [bySeason]: the next higher number in the same
 * season, else the first episode of the next season (seasons in ascending order), else null at
 * the end of the series. Returns null if ([season], [number]) is not present.
 */
fun nextEpisode(
    bySeason: Map<Int, List<ProviderEpisode>>,
    season: Int,
    number: Int,
): ProviderEpisode? {
    val current = bySeason[season].orEmpty()
    if (current.none { it.number == number }) return null
    return current.filter { it.number > number }.minByOrNull { it.number }
        ?: bySeason.keys.filter { it > season }.sorted()
            .firstNotNullOfOrNull { key -> bySeason[key]?.minByOrNull { it.number } }
}
