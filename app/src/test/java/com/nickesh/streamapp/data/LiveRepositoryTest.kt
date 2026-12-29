package com.nickesh.streamapp.data

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LiveRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val categories = mutableListOf<Pair<String, String>>()
    private val streams = ConcurrentHashMap<String, List<Pair<Int, String>>>()
    private val failing: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val requests = CopyOnWriteArrayList<String>()
    private var selected = listOf("US", "UK")
    private var epg = """{"epg_listings":[]}"""
    private val tmdb = FakeTitles()

    private class FakeTitles : TitleSource {
        val searched = mutableListOf<Pair<Kind, String>>()
        val backdrops = mutableMapOf<Kind, List<String?>>()
        var failing = false

        override suspend fun trending(kind: Kind) = emptyList<TitleSummary>()

        override suspend fun discover(kind: Kind, genreId: Int, page: Int) =
            TitlePage(emptyList(), page, 1)

        override suspend fun search(kind: Kind, query: String, page: Int): TitlePage {
            searched += kind to query
            if (failing) throw IOException("down")
            val titles = backdrops[kind].orEmpty().mapIndexed { at, url ->
                TitleSummary(at, kind, query, null, null, null, emptyList(), null, url)
            }
            return TitlePage(titles, page, 1)
        }
    }

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                val action = url.queryParameter("action")!!
                val id = url.queryParameter("category_id")
                val key = when (action) {
                    "get_live_categories" -> "categories"
                    "get_short_epg" -> "epg:${url.queryParameter("stream_id")}"
                    else -> id ?: "all"
                }
                requests += key
                if (key in failing) return MockResponse().setResponseCode(500)
                if (key.startsWith("epg:")) return MockResponse().setBody(epg)
                val body = when (key) {
                    "categories" -> categories.map { (id, name) ->
                        """{"category_id":"$id","category_name":"$name"}"""
                    }
                    "all" -> streams.toSortedMap().flatMap { (id, rows) -> rows.map { row(id, it) } }
                    else -> streams[key].orEmpty().map { row(key, it) }
                }
                return MockResponse().setBody(body.joinToString(",", "[", "]"))
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        AdultGate.hide()
        server.shutdown()
    }

    private fun row(categoryId: String, channel: Pair<Int, String>) =
        """{"stream_id":${channel.first},"name":"${channel.second}","category_id":"$categoryId"}"""

    private fun category(id: String, name: String, vararg channels: Pair<Int, String>) {
        categories += id to name
        streams[id] = channels.toList()
    }

    private fun numbered(ids: IntRange) = ids.map { it to "CH $it" }.toTypedArray()

    // Later than the real time of the write, so that what is written after a mark is newer than it.
    private var clock = 1_000L

    private val repo by lazy {
        val client = XtreamClient(OkHttpClient(), server.url("/").toString(), "u", "p")
        LiveRepository(LiveCatalog(client, folder.root) { clock }, client, tmdb) { selected }
    }

    private fun List<Channel>.ids() = map { it.streamId }

    private var reads = 0

    /** As if the user changed regions just after they were first read. */
    private fun changingRepo(): LiveRepository {
        category("5", "UK| SPORTS", 300 to "UK SPORT")
        category("6", "US| SPORTS", 400 to "US SPORT")
        val client = XtreamClient(OkHttpClient(), server.url("/").toString(), "u", "p")
        return LiveRepository(LiveCatalog(client, folder.root), client, tmdb) {
            if (reads++ == 0) listOf("US") else listOf("UK")
        }
    }

    @Test
    fun contentSectionsReadTheRegionsOnce() = runTest {
        val sections = changingRepo().contentSections()
        assertEquals(listOf(400), sections.flatMap { it.channels }.ids())
        assertEquals(1, reads)
    }

    @Test
    fun searchIndexReadsTheRegionsOnce() = runTest {
        val index = changingRepo().searchIndex(Scope.REGIONS)
        assertEquals(listOf(400), index.ids())
        assertEquals(1, reads)
    }

    private fun sample() {
        category("1", "AR| NEWS", 100 to "AR ONE")
        category("2", "AR| SPORTS")
        category("3", "AR| MOVIES")
        category("4", "ASIA| NEPAL", 200 to "## NEPAL ##", 201 to "NP ONE", 202 to "NP TWO")
        category("5", "UK| SKY SPORTS ᴴᴰ", 300 to "UK SPORT")
        category("6", "US| ENTERTAINMENT", 400 to "US FUN")
        category("7", "US| CINEMA", 500 to "US FILM")
        category("8", "DE| KINDER", 600 to "DE KID")
        category("9", "##### VIP #####")
        category("10", "UK| KIDS", 700 to "#####", 701 to "- NO EVENT STREAMING -")
    }

    @Test
    fun `regions promote US UK and Nepal then go by category count`() = runTest {
        sample()
        selected = listOf("DE")

        val regions = repo.regions()

        assertEquals(listOf("US", "UK", "NEPAL", "AR", "DE"), regions.map { it.code })
        assertEquals(listOf(2, 2, 1, 3, 1), regions.map { it.categoryCount })
        assertEquals("Nepal", regions[2].name)
        assertTrue(regions.all { it.channelCount == null })
    }

    @Test
    fun `content sections cover the selected regions in order and omit empty ones`() = runTest {
        sample()

        val sections = repo.contentSections()

        assertEquals(listOf("Sports", "Movies", "Entertainment"), sections.map { it.type })
        assertEquals(listOf(300), sections[0].channels.ids())
        assertEquals("UK", sections[0].channels.single().region)
        assertEquals(listOf(500), sections[1].channels.ids())
        assertEquals("US", sections[2].channels.single().region)
        assertTrue(requests.none { it in listOf("1", "2", "3", "4", "8", "9") })
    }

    @Test
    fun `no selection means the default regions`() = runTest {
        sample()
        selected = emptyList()

        val general = repo.contentSections().single { it.type == "General" }

        assertEquals(listOf(201, 202), general.channels.ids())
    }

    @Test
    fun `a section is capped and shares the room between regions`() = runTest {
        category("1", "US| SPORTS A", *numbered(1..50))
        category("2", "US| SPORTS B", *numbered(51..100))
        category("3", "US| SPORTS C", *numbered(101..150))
        category("4", "UK| SPORTS", *numbered(151..200))

        val channels = repo.contentSections().single().channels

        assertEquals((1..10).toList() + (151..160), channels.ids())
        assertTrue("2" !in requests && "3" !in requests)
    }

    @Test
    fun `a failing category costs only its own channels`() = runTest {
        sample()
        failing += "5"

        assertEquals(listOf("Movies", "Entertainment"), repo.contentSections().map { it.type })
    }

    @Test
    fun `a small country is one flat group`() = runTest {
        sample()

        val groups = repo.countryChannels("NEPAL")

        assertEquals(listOf(""), groups.map { it.first })
        assertEquals(listOf(201, 202), groups.single().second.ids())
        assertEquals("NEPAL", groups.single().second.first().region)
    }

    @Test
    fun `a big country is grouped by cleaned category name`() = runTest {
        category("1", "US| NEWS ᴴᴰ", *numbered(1..30))
        category("2", "US| NEWS ʰᵉᵛᶜ", *numbered(31..40))
        category("3", "US| SPORTS", *numbered(41..60))
        category("4", "US| EMPTY")

        val groups = repo.countryChannels("US")

        assertEquals(listOf("NEWS", "SPORTS"), groups.map { it.first })
        assertEquals((1..40).toList(), groups[0].second.ids())
    }

    @Test
    fun `a region with no categories is empty`() = runTest {
        sample()

        assertEquals(emptyList<Pair<String, List<Channel>>>(), repo.countryChannels("ZZ"))
    }

    @Test
    fun `a country whose every category fails is thrown`() {
        sample()
        failing += "4"

        assertThrows(IOException::class.java) { runBlocking { repo.countryChannels("NEPAL") } }
    }

    @Test
    fun `a category is paged and says when there is no more`() = runTest {
        category("1", "US| NEWS", 99 to "#####", *numbered(1..5), 98 to "- NO EVENT -")

        val (first, more) = repo.channelsByCategory("1", 1, 2)
        val (last, moreAfterLast) = repo.channelsByCategory("1", 3, 2)
        val (beyond, moreBeyond) = repo.channelsByCategory("1", 9, 2)

        assertEquals(listOf(1, 2), first.ids())
        assertEquals("US", first.first().region)
        assertTrue(more)
        assertEquals(listOf(5), last.ids())
        assertEquals(false, moreAfterLast)
        assertEquals(emptyList<Channel>() to false, beyond to moreBeyond)
    }

    @Test
    fun `an unknown category is filed under OTHER`() = runTest {
        streams["77"] = listOf(1 to "LOST")

        assertEquals("OTHER", repo.channelsByCategory("77", 1, 10).first.single().region)
    }

    @Test
    fun `searching the selected regions leaves the others out and is built once`() = runTest {
        sample()

        val first = repo.searchIndex(Scope.REGIONS)
        val second = repo.searchIndex(Scope.REGIONS)

        assertEquals(setOf(300, 400, 500), first.ids().toSet())
        assertEquals(first, second)
        assertEquals(1, requests.count { it == "5" })
        assertTrue("all" !in requests)
    }

    @Test
    fun `a changed selection rebuilds the search index`() = runTest {
        sample()
        repo.searchIndex(Scope.REGIONS)
        selected = listOf("DE")

        assertEquals(listOf(600), repo.searchIndex(Scope.REGIONS).ids())
    }

    @Test
    fun `searching all countries takes one request and keeps it`() = runTest {
        sample()

        val all = repo.searchIndex(Scope.ALL)
        repo.searchIndex(Scope.ALL)

        assertEquals(setOf(100, 201, 202, 300, 400, 500, 600), all.ids().toSet())
        assertEquals("AR", all.first { it.streamId == 100 }.region)
        assertEquals(listOf("categories", "all"), requests.toList())
    }

    @Test
    fun `a failed search is thrown and tried again`() {
        sample()
        failing += "all"

        assertThrows(IOException::class.java) { runBlocking { repo.searchIndex(Scope.ALL) } }
        failing.clear()

        assertEquals(7, runBlocking { repo.searchIndex(Scope.ALL) }.size)
    }

    @Test
    fun `a partial search index is not kept`() = runTest {
        sample()
        failing += "5"

        assertEquals(setOf(400, 500), repo.searchIndex(Scope.REGIONS).ids().toSet())
        failing.clear()

        assertEquals(setOf(300, 400, 500), repo.searchIndex(Scope.REGIONS).ids().toSet())
    }

    private fun channel(epgChannelId: String?) =
        Channel(501, "UK: NEWS", null, epgChannelId, "1", "UK", false)

    private fun listing(title: String, start: Int, stop: Int, now: Int) =
        """{"title":"$title","start_timestamp":"$start","stop_timestamp":"$stop","now_playing":$now}"""

    @Test
    fun `a channel with no guide id asks for nothing`() = runTest {
        assertNull(repo.nowPlaying(channel(null), 150_000))
        assertNull(repo.nowPlaying(channel("  "), 150_000))
        assertEquals(emptyList<String>(), requests.toList())
    }

    @Test
    fun `now playing is the current listing and what follows it`() = runTest {
        epg = """{"epg_listings":[${listing("TmV3c2RheQ==", 100, 200, 1)},
            ${listing("U3BvcnRzZGF5", 200, 300, 0)}]}"""

        assertEquals(
            NowPlaying("Newsday", "Sportsday", 100, 200),
            repo.nowPlaying(channel("news.uk"), 150_000),
        )
        assertEquals(listOf("epg:501"), requests.toList())
    }

    @Test
    fun `a guide that fails to load is nothing`() = runTest {
        failing += "epg:501"

        assertNull(repo.nowPlaying(channel("news.uk"), 150_000))
        assertEquals(listOf("epg:501"), requests.toList())
    }

    @Test
    fun `the backdrop comes from the first film found`() = runTest {
        tmdb.backdrops[Kind.MOVIE] = listOf("film-1", "film-2")
        tmdb.backdrops[Kind.SERIES] = listOf("series-1")

        assertEquals("film-1", repo.backdropFor("Dune"))
        assertEquals(listOf(Kind.MOVIE to "Dune"), tmdb.searched)
    }

    @Test
    fun `a series is tried when the film has no backdrop`() = runTest {
        tmdb.backdrops[Kind.MOVIE] = listOf(null)
        tmdb.backdrops[Kind.SERIES] = listOf("series-1")

        assertEquals("series-1", repo.backdropFor("Dune"))
    }

    @Test
    fun `no match or a failed search is no backdrop`() = runTest {
        assertNull(repo.backdropFor("Local Nepali News"))
        assertEquals(listOf(Kind.MOVIE, Kind.SERIES), tmdb.searched.map { it.first })
        tmdb.failing = true

        assertNull(repo.backdropFor("Dune"))
    }

    @Test
    fun `a blank title is not searched for`() = runTest {
        assertNull(repo.backdropFor(""))
        assertNull(repo.backdropFor("   "))
        assertEquals(emptyList<Pair<Kind, String>>(), tmdb.searched)
    }

    @Test
    fun `a section pages through its categories only as far as needed`() = runTest {
        category("1", "US| SPORTS A", *numbered(1..3))
        category("2", "US| NEWS", *numbered(90..91))
        category("3", "DE| SPORTS", *numbered(80..81))
        category("4", "UK| SPORTS", *numbered(3..5))
        for (n in 5..12) category("$n", "UK| SPORTS $n", (100 + n) to "CH $n")
        val page = repo.sectionPager("Sports", pageSize = 2)

        val (first, more) = page(1)

        assertEquals(listOf(1, 2), first.ids())
        assertTrue(more)
        assertTrue("2" !in requests && "3" !in requests && "12" !in requests)
        val rest = generateSequence { runBlocking { page(2) } }.takeWhileInclusive { it.second }
        assertEquals(
            listOf(3, 4, 5) + (105..112).toList(),
            rest.flatMap { it.first }.map { it.streamId },
        )
    }

    private fun <T> Sequence<T>.takeWhileInclusive(more: (T) -> Boolean): List<T> {
        val taken = mutableListOf<T>()
        for (item in this) {
            taken += item
            if (!more(item)) break
        }
        return taken
    }

    @Test
    fun `a failed category is left for later and then thrown`() = runTest {
        category("1", "US| SPORTS A", *numbered(1..2))
        category("2", "US| SPORTS B", *numbered(3..4))
        failing += "1"
        val page = repo.sectionPager("Sports", pageSize = 10)

        val (first, more) = page(1)
        assertEquals(listOf(3, 4), first.ids())
        assertTrue(more)
        assertThrows(IOException::class.java) { runBlocking { page(2) } }

        failing.clear()
        val (second, moreAfter) = page(2)
        assertEquals(listOf(1, 2), second.ids())
        assertEquals(false, moreAfter)
    }

    @Test
    fun `a section with no categories is an empty last page`() = runTest {
        sample()

        assertEquals(emptyList<Channel>() to false, repo.sectionPager("Music", 10)(1))
    }

    private fun landingIds(landing: Pair<List<ContentSection>, List<Region>>) =
        landing.first.flatMap { it.channels }.ids()

    @Test
    fun aRefreshedLandingHasAChannelAddedSinceTheCacheWasWritten() = runTest {
        category("5", "UK| SPORTS", 300 to "UK SPORT")
        repo.contentSections()
        streams["5"] = listOf(300 to "UK SPORT", 301 to "UK PPV")
        requests.clear()

        assertEquals(listOf(300), repo.contentSections().flatMap { it.channels }.ids())
        val landing = repo.refreshLanding()

        assertEquals(listOf(300, 301), landingIds(landing))
        assertEquals(listOf("UK"), landing.second.map { it.code })
        // The categories are asked for once, and only the landing's channels with them.
        assertEquals(listOf("categories", "5"), requests.toList())
    }

    @Test
    fun aCategoryThatFailsToRefreshKeepsItsCachedChannels() = runTest {
        category("5", "UK| SPORTS", 300 to "UK SPORT")
        category("6", "UK| NEWS", 400 to "UK NEWS")
        repo.contentSections()
        failing += "5"

        assertEquals(listOf(300, 400), landingIds(repo.refreshLanding()))
    }

    @Test
    fun aRefreshInWhichNoChannelsLoadThrows() = runTest {
        category("5", "UK| SPORTS", 300 to "UK SPORT")
        repo.contentSections()
        failing += "5"

        assertThrows(IOException::class.java) { runBlocking { repo.refreshLanding() } }
    }

    @Test
    fun aRefreshWithoutCategoriesThrows() = runTest {
        category("5", "UK| SPORTS", 300 to "UK SPORT")
        repo.contentSections()
        failing += "categories"

        assertThrows(IOException::class.java) { runBlocking { repo.refreshLanding() } }
    }

    /** Both surfaces under the landing, read once so that they are cached. */
    private suspend fun primed() {
        category("5", "UK| SPORTS", 300 to "UK SPORT")
        repo.sectionPager("Sports", 10)(1)
        repo.searchIndex(Scope.REGIONS)
        streams["5"] = listOf(300 to "UK SPORT", 301 to "UK PPV")
        requests.clear()
    }

    private suspend fun sportsPage() = repo.sectionPager("Sports", 10)(1).first.ids()

    @Test
    fun afterInvalidationSeeAllAndCountryPagesAskTheProviderAgain() = runTest {
        primed()
        assertEquals(listOf(300), sportsPage())

        clock++
        repo.invalidateChannels()

        assertEquals(listOf(300, 301), sportsPage())
        assertEquals(listOf(300, 301), repo.countryChannels("UK").flatMap { it.second }.ids())
        assertEquals(listOf("5"), requests.toList())
    }

    @Test
    fun afterInvalidationSearchIsBuiltAgain() = runTest {
        primed()
        assertEquals(listOf(300), repo.searchIndex(Scope.REGIONS).ids())

        clock++
        repo.invalidateChannels()

        assertEquals(listOf(300, 301), repo.searchIndex(Scope.REGIONS).ids())
    }

    @Test
    fun anInvalidationReachesAnotherRepositorysSearchToo() = runTest {
        primed()
        val client = XtreamClient(OkHttpClient(), server.url("/").toString(), "u", "p")
        val other = LiveRepository(LiveCatalog(client, folder.root) { clock }, client, tmdb) { selected }

        clock++
        other.invalidateChannels()

        assertEquals(listOf(300, 301), repo.searchIndex(Scope.REGIONS).ids())
    }

    @Test
    fun offlineAfterInvalidationTheCachedChannelsAreStillThere() = runTest {
        primed()
        clock++
        repo.invalidateChannels()
        failing += "5"

        assertEquals(listOf(300), sportsPage())
        assertEquals(listOf(300), repo.searchIndex(Scope.REGIONS).ids())

        // An index made of old channels is not kept.
        failing.clear()
        assertEquals(listOf(300, 301), repo.searchIndex(Scope.REGIONS).ids())
    }

    @Test
    fun whatARefreshedLandingWroteIsReadAgainWithoutAsking() = runTest {
        category("5", "UK| SPORTS", 300 to "UK SPORT")
        category("6", "UK| NEWS")
        repo.contentSections()
        clock++
        // As the view model does: the mark is as of before the fetch.
        val since = repo.invalidationMark()
        repo.refreshLanding()
        clock++
        repo.invalidateChannels(since)
        requests.clear()

        assertEquals(listOf(300), repo.contentSections().flatMap { it.channels }.ids())
        assertEquals(emptyList<String>(), requests.toList())
    }

    /** Clean and adult names, both of categories and of channels. */
    private fun mixed() {
        category("1", "US| SPORTS", 100 to "US SPORT", 101 to "US: PLAYBOY TV")
        category("2", "US| ADULT", 200 to "US CHANNEL 2")
        category("3", "US| NEWS", 300 to "US XXX")
        category("4", "DE| XXX", 400 to "DE CHANNEL 4")
        category("5", "UK| FOR ADULT", 500 to "UK CHANNEL 5")
        category("6", "UK| SPORTS", 600 to "UK SPORT")
    }

    private fun sectionIds(sections: List<ContentSection>) =
        sections.associate { it.type to it.channels.ids().sorted() }

    @Test
    fun `hidden adult categories are not counted and a region of only them is gone`() = runTest {
        mixed()

        val locked = repo.regions()
        assertEquals(listOf("US" to 2, "UK" to 1), locked.map { it.code to it.categoryCount })
        // Europe has only the UK left, and Germany's continent count goes with it.
        assertEquals(
            listOf(Continent.AMERICAS to 1, Continent.EUROPE to 1),
            groupByContinent(locked).map { it.first to it.second.size },
        )

        AdultGate.reveal()
        val open = repo.regions()
        assertEquals(
            listOf("US" to 3, "UK" to 2, "DE" to 1),
            open.map { it.code to it.categoryCount },
        )
        assertEquals(2, groupByContinent(open).single { it.first == Continent.EUROPE }.second.size)
        assertEquals(listOf("categories"), requests.toList())
    }

    @Test
    fun `a continent with only adult regions is gone while hidden`() = runTest {
        category("1", "US| SPORTS", 100 to "US SPORT")
        category("2", "DE| XXX", 200 to "DE CHANNEL")

        assertEquals(listOf(Continent.AMERICAS), groupByContinent(repo.regions()).map { it.first })
    }

    @Test
    fun `content sections hide adult channels and emptied sections until revealed`() = runTest {
        mixed()

        assertEquals(mapOf("Sports" to listOf(100, 600)), sectionIds(repo.contentSections()))
        assertTrue(requests.none { it in listOf("2", "5") })

        AdultGate.reveal()
        val open = sectionIds(repo.contentSections())
        assertEquals(listOf(100, 101, 600), open["Sports"])
        assertEquals(listOf(300), open["News"])
        assertEquals(setOf(100, 101, 200, 300, 500, 600), open.values.flatten().toSet())

        AdultGate.hide()
        requests.clear()
        assertEquals(mapOf("Sports" to listOf(100, 600)), sectionIds(repo.contentSections()))
        assertEquals(emptyList<String>(), requests.toList())
    }

    @Test
    fun `a refreshed landing hides adult content`() = runTest {
        mixed()

        val (sections, regions) = repo.refreshLanding()

        assertEquals(mapOf("Sports" to listOf(100, 600)), sectionIds(sections))
        assertEquals(listOf("US", "UK"), regions.map { it.code })
    }

    @Test
    fun `the search index is filtered both ways without asking again`() = runTest {
        mixed()

        for (scope in Scope.entries) {
            val hidden = setOf(100, 600)
            AdultGate.hide()
            assertEquals(hidden, repo.searchIndex(scope).ids().toSet())
            requests.clear()

            AdultGate.reveal()
            val all = repo.searchIndex(scope).ids().toSet()
            assertTrue(all.containsAll(setOf(100, 101, 200, 300, 500, 600)))
            assertEquals(scope == Scope.ALL, 400 in all)
            AdultGate.hide()
            assertEquals(hidden, repo.searchIndex(scope).ids().toSet())
            assertEquals(emptyList<String>(), requests.toList())
        }
    }

    @Test
    fun `a country page hides adult channels and categories until revealed`() = runTest {
        mixed()

        assertEquals(listOf(100), repo.countryChannels("US").flatMap { it.second }.ids())
        assertEquals(emptyList<Pair<String, List<Channel>>>(), repo.countryChannels("DE"))

        AdultGate.reveal()
        assertEquals(
            listOf(100, 101, 200, 300),
            repo.countryChannels("US").flatMap { it.second }.ids().sorted(),
        )
        assertEquals(listOf(400), repo.countryChannels("DE").flatMap { it.second }.ids())
    }

    @Test
    fun `a category page hides adult channels and an adult category is empty`() = runTest {
        mixed()

        assertEquals(listOf(100), repo.channelsByCategory("1", 1, 10).first.ids())
        assertEquals(emptyList<Channel>() to false, repo.channelsByCategory("2", 1, 10))

        AdultGate.reveal()
        assertEquals(listOf(200), repo.channelsByCategory("2", 1, 10).first.ids())
    }

    @Test
    fun `a section pager starts over from page one with what is now shown`() = runTest {
        mixed()
        val page = repo.sectionPager("Sports", 10)
        assertEquals(listOf(600, 100), page(1).first.ids().sortedByDescending { it })

        AdultGate.reveal()
        assertEquals(listOf(100, 101, 600), page(1).first.ids().sorted())

        AdultGate.hide()
        assertEquals(listOf(100, 600), page(1).first.ids().sorted())
    }

    @Test
    fun `the categories to keep off saved rails are the adult ones while hidden`() = runTest {
        mixed()

        assertEquals(setOf("2", "4", "5"), repo.hiddenCategoryIds())

        AdultGate.reveal()
        assertEquals(emptySet<String>(), repo.hiddenCategoryIds())
    }
}
