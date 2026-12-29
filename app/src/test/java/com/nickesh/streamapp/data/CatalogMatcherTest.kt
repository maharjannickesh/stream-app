package com.nickesh.streamapp.data

import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogMatcherTest {
    private fun entry(
        id: Int,
        rawName: String,
        tmdbId: Int? = null,
        year: String? = null,
        quality: String? = null,
        kind: Kind = Kind.MOVIE,
    ) = ProviderEntry(id, kind, rawName, tmdbId, year, null, quality, null)

    private fun title(
        title: String,
        year: String? = "2021",
        tmdbId: Int = 100,
        kind: Kind = Kind.MOVIE,
    ) = TitleSummary(tmdbId, kind, title, year, null, null, emptyList(), null, null)

    private fun ids(t: TitleSummary, vararg entries: ProviderEntry) =
        CatalogMatcher(entries.toList()).match(t).map { it.id }

    @Test
    fun match_byTmdbId_ignoresNameDifferences() {
        assertEquals(listOf(1), ids(title("Dune"), entry(1, "Duna - Parte Uno", tmdbId = 100, year = "1999")))
    }

    @Test
    fun match_byTitleAndYear_whenNoTmdbId() {
        assertEquals(
            listOf(1),
            ids(title("Spider-Man: No Way Home"), entry(1, "EN - Spider Man No Way Home (2021) 4K", year = "2021")),
        )
    }

    @Test
    fun match_byTitle_whenEitherSideHasNoYear() {
        assertEquals(listOf(1), ids(title("Dune"), entry(1, "Dune")))
        assertEquals(listOf(1), ids(title("Dune", year = null), entry(1, "Dune", year = "1984")))
    }

    @Test
    fun match_sameTitleDifferentYear_isNoMatch() {
        assertEquals(emptyList<Int>(), ids(title("Dune"), entry(1, "Dune (1984)", year = "1984")))
    }

    @Test
    fun match_entryWithAnotherTmdbId_isNotMatchedByTitle() {
        assertEquals(emptyList<Int>(), ids(title("Dune"), entry(1, "Dune", tmdbId = 841, year = "2021")))
    }

    @Test
    fun match_movieNeverMatchesSeries() {
        assertEquals(
            emptyList<Int>(),
            ids(
                title("Fargo"),
                entry(1, "Other", tmdbId = 100, kind = Kind.SERIES),
                entry(2, "Fargo", kind = Kind.SERIES),
                entry(3, "It - Fargo", kind = Kind.SERIES),
            ),
        )
    }

    @Test
    fun match_sortsBestQualityFirst() {
        assertEquals(
            listOf(5, 4, 3, 2, 1),
            ids(
                title("Dune"),
                entry(1, "Dune", tmdbId = 100),
                entry(2, "Dune SD", tmdbId = 100, quality = "SD"),
                entry(3, "Dune HD", tmdbId = 100, quality = "720p"),
                entry(4, "Dune FHD", tmdbId = 100, quality = "1080p"),
                entry(5, "Dune 4K", tmdbId = 100, quality = "4K"),
            ),
        )
    }

    @Test
    fun match_tmdbIdWinsOverTitle() {
        assertEquals(
            listOf(2),
            ids(
                title("Dune"),
                entry(1, "Dune", year = "2021", quality = "4K"),
                entry(2, "Dune SD", tmdbId = 100, quality = "SD"),
            ),
        )
    }

    @Test
    fun match_fallsBackToRawName_whenCleaningDroppedALeadingWord() {
        // "It - " reads as the Italian prefix, so the cleaned title is only "Chapter Two".
        assertEquals("Chapter Two", NameTags.cleanTitle("It - Chapter Two"))

        assertEquals(listOf(1), ids(title("It Chapter Two", year = "2019"), entry(1, "It - Chapter Two")))
    }

    @Test
    fun match_rawNameFallback_ignoresYearAndQualityTags() {
        assertEquals(
            listOf(1),
            ids(title("It Chapter Two", year = "2019"), entry(1, "It - Chapter Two (2019) 4K", year = "2019")),
        )
    }

    @Test
    fun match_cleanedTitleWinsOverRawName() {
        assertEquals(
            listOf(2),
            ids(title("It Chapter Two", year = null), entry(1, "It - Chapter Two"), entry(2, "EN - It Chapter Two")),
        )
    }

    @Test
    fun match_rawNameFallback_stillRequiresTheSameYear() {
        assertEquals(
            emptyList<Int>(),
            ids(title("It Chapter Two", year = "2019"), entry(1, "It - Chapter Two", year = "1990")),
        )
    }

    @Test
    fun match_entryWhoseCleanedAndRawNamesAgree_isMatchedByTheCleanedName() {
        assertEquals(NameTags.cleanTitle("Dune (2021) 4K"), NameTags.titleKeepingPrefix("Dune (2021) 4K"))

        assertEquals(listOf(1), ids(title("Dune"), entry(1, "Dune (2021) 4K", year = "2021")))
    }

    @Test
    fun match_titlesWithNothingToCompare_neverMatch() {
        assertEquals(emptyList<Int>(), ids(title(""), entry(1, "***")))
    }

    @Test
    fun copies_areThoseWithThatKindAndId_bestQualityFirst() {
        val matcher = CatalogMatcher(
            listOf(
                entry(1, "A", tmdbId = 100, quality = "720p"),
                entry(2, "A", tmdbId = 100, quality = "4K"),
                entry(3, "A", tmdbId = 100, kind = Kind.SERIES),
                entry(4, "A", tmdbId = 7),
                entry(5, "A"),
            ),
        )

        assertEquals(listOf(2, 1), matcher.copies(Kind.MOVIE, 100).map { it.id })
        assertEquals(listOf(3), matcher.copies(Kind.SERIES, 100).map { it.id })
    }

    @Test
    fun copies_ofAnUnknownId_areEmpty() {
        val matcher = CatalogMatcher(listOf(entry(1, "A", tmdbId = 100), entry(2, "B")))

        assertEquals(emptyList<ProviderEntry>(), matcher.copies(Kind.MOVIE, 5))
    }

    private fun copies(vararg qualities: String?) =
        qualities.mapIndexed { i, q -> entry(i + 1, "Dune", quality = q) }

    private val ladder = copies("4K", "1080p", "720p", "SD")

    @Test
    fun preferredSource_noCap_isTheHighest() {
        assertEquals("4K", preferredSource(ladder, null).quality)
    }

    @Test
    fun preferredSource_takesTheCappedQuality() {
        assertEquals("720p", preferredSource(ladder, "720p").quality)
    }

    @Test
    fun preferredSource_takesTheHighestBelowTheCap() {
        assertEquals("SD", preferredSource(copies("4K", "SD"), "720p").quality)
    }

    @Test
    fun preferredSource_allAboveCap_isTheLowestTagged() {
        assertEquals("1080p", preferredSource(copies("4K", "1080p", null), "720p").quality)
    }

    @Test
    fun preferredSource_neverPromotesAnUntaggedCopy() {
        assertEquals("1080p", preferredSource(copies("1080p", null), "SD").quality)
    }

    @Test
    fun preferredSource_onlyUntagged_isTheFirst() {
        assertEquals(1, preferredSource(copies(null, null), "720p").id)
    }

    @Test
    fun preferredSource_unknownCap_isTheHighest() {
        assertEquals("4K", preferredSource(ladder, "480p").quality)
    }
}
