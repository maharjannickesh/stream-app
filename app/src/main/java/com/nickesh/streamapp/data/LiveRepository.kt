package com.nickesh.streamapp.data

import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val SECTION_LIMIT = 20
// Keeps one long category from filling a section by itself.
private const val SECTION_PER_CATEGORY = 10
/** A country with no more channels than this is shown as one grid. */
private const val FLAT_COUNTRY_LIMIT = 40
// The provider is asked for one category at a time, and not for all of them at once.
private const val PARALLEL_FETCHES = 6

private const val OTHER_REGION = "OTHER"
private val PROMOTED_REGIONS = listOf("US", "UK", "NEPAL")
private val CONTENT_ORDER = listOf(
    "Sports", "News", "Movies", "Entertainment", "Kids", "Documentary", "Music", "General",
)

/** [channelCount] is null when it is not known without loading every category. */
data class Region(
    val code: String,
    val name: String,
    val categoryCount: Int,
    val channelCount: Int?,
)

data class ContentSection(val type: String, val channels: List<Channel>)

/** How far a channel search looks. */
enum class Scope { REGIONS, ALL }

/**
 * The Live TV section. [regions] gives the user's chosen ones; none chosen means the defaults.
 * Every call throws if the categories cannot be loaded. A category whose channels cannot be loaded
 * is left out, except by [channelsByCategory], which throws so a pager can tell that from the end.
 * Until [AdultGate] is opened, adult-named categories and channels are left out of every answer,
 * though not out of what is cached, so opening it asks the provider for nothing already had.
 */
class LiveRepository(
    private val catalog: LiveCatalog,
    private val client: XtreamClient,
    private val tmdb: TitleSource,
    private val regions: () -> List<String>,
) {
    private val searchLock = Mutex()
    private val searchIndexes = mutableMapOf<Any, SearchIndex>()
    // The count of invalidations when the indexes were last emptied.
    private var indexedAt = LiveCatalog.invalidations

    suspend fun regions(): List<Region> = regionsOf(categories())

    private fun regionsOf(categories: List<LiveCategory>): List<Region> =
        categories.groupBy { it.region() }
            .map { (code, found) -> Region(code, RegionNames.of(code), found.size, null) }
            .sortedWith(
                compareBy<Region> {
                    PROMOTED_REGIONS.indexOf(it.code).takeIf { at -> at >= 0 }
                        ?: PROMOTED_REGIONS.size
                }.thenByDescending { it.categoryCount }.thenBy { it.code },
            )

    /** The chosen regions' channels by kind of content, a few of each. */
    suspend fun contentSections(): List<ContentSection> {
        // Read once, here and below: the choice can change while a load is under way.
        val chosen = selected()
        return sectionsOf(categories(), chosen, catalog::channels)
    }

    /**
     * [contentSections] and [regions] as the provider has them now, whatever the cache's age. Only
     * the categories the sections sample are asked for. One that fails keeps its cached channels;
     * throws if the categories fail, or if no channels could be fetched at all.
     */
    suspend fun refreshLanding(): Pair<List<ContentSection>, List<Region>> {
        val chosen = selected()
        val listed = catalog.refreshCategories().withoutSeparators()
        if (listed.isEmpty()) throw IOException("Live categories failed to load")
        val categories = listed.allowedCategories()
        val fetched = AtomicInteger()
        val failed = AtomicInteger()
        val sections = sectionsOf(categories, chosen) { id ->
            val fresh = attempt { catalog.refreshChannels(id) }
            if (fresh == null) failed.incrementAndGet() else fetched.incrementAndGet()
            fresh ?: catalog.channels(id)
        }
        if (failed.get() > 0 && fetched.get() == 0) throw IOException("Live channels failed to load")
        return sections to regionsOf(categories)
    }

    /** Taken before [refreshLanding], to invalidate as of. */
    fun invalidationMark(): Long = catalog.invalidationMark()

    /**
     * Makes every page and search under the landing ask again, when next read, for channels cached
     * before [since].
     */
    suspend fun invalidateChannels(since: Long = invalidationMark()) =
        catalog.invalidateChannels(since)

    /** Whether the landing can be had without asking the provider for its categories. */
    suspend fun hasCache(): Boolean = catalog.hasCache()

    private suspend fun sectionsOf(
        categories: List<LiveCategory>,
        chosen: List<String>,
        channelsOf: suspend (String) -> List<Channel>,
    ): List<ContentSection> {
        val regionIds = categories.regionIds()
        val buckets = categories.inRegions(chosen).groupBy { it.contentType() }
        return coroutineScope {
            CONTENT_ORDER.map { type ->
                async {
                    val found = sample(buckets[type].orEmpty(), regionIds, chosen, channelsOf)
                    ContentSection(type, found)
                }
            }.awaitAll()
        }.filter { it.channels.isNotEmpty() }
    }

    /**
     * A region's channels under their category names, or for a small region all of them under "".
     * Categories that differ only in codec or quality share a name, so they are merged.
     */
    suspend fun countryChannels(region: String): List<Pair<String, List<Channel>>> {
        val categories = categories()
        val wanted = categories.filter { it.region() == region }
        val loaded = load(wanted, categories.regionIds())
            .map { (category, channels) -> category to channels.allowed() }
        val groups = loaded.groupBy(
            { (category, _) ->
                LiveNaming.clean(LiveNaming.region(category.rawName).second).ifEmpty { "Other" }
            },
            { (_, channels) -> channels },
        ).map { (name, lists) -> name to lists.flatten().distinctBy { it.streamId } }
            .filter { it.second.isNotEmpty() }
        val all = groups.flatMap { it.second }.distinctBy { it.streamId }
        return when {
            all.isEmpty() -> emptyList()
            all.size <= FLAT_COUNTRY_LIMIT -> listOf("" to all)
            else -> groups
        }
    }

    /** One page of a category, counting from 1, and whether there are more. */
    suspend fun channelsByCategory(
        categoryId: String,
        page: Int,
        pageSize: Int,
    ): Pair<List<Channel>, Boolean> {
        if (categoryId in hiddenCategoryIds()) return emptyList<Channel>() to false
        val all = catalog.channels(categoryId).shown(categories().regionIds()).allowed()
        val from = (page - 1) * pageSize
        return all.drop(from).take(pageSize) to (from + pageSize < all.size)
    }

    /**
     * Every channel of one kind of content in the chosen regions, [pageSize] at a time, loading
     * categories only as a page needs them. The pager keeps its own place, so it is for one reader
     * asking in order: page 1 starts it over, and later numbers are not used. A category that fails
     * is tried again later; a call with nothing but failures to give throws.
     */
    fun sectionPager(type: String, pageSize: Int): suspend (Int) -> Pair<List<Channel>, Boolean> {
        var waiting: ArrayDeque<LiveCategory>? = null
        var regionIds = emptyMap<String, String>()
        val ready = ArrayDeque<Channel>()
        val seen = HashSet<Int>()
        return { number ->
            if (number <= 1) {
                waiting = null
                ready.clear()
                seen.clear()
            }
            val queue = waiting ?: categories().let { all ->
                regionIds = all.regionIds()
                val order = selected()
                ArrayDeque(
                    all.inRegions(order)
                        .filter { it.contentType() == type }
                        .sortedBy { order.indexOf(it.region()) },
                ).also { waiting = it }
            }
            // Failed ones go to the back, so the front of the queue is still untried.
            var failures = 0
            while (ready.size < pageSize && queue.size > failures) {
                val batch = queue.take(minOf(PARALLEL_FETCHES, queue.size - failures))
                val results = coroutineScope {
                    batch.map { category ->
                        async { attempt { catalog.channels(category.id).shown(regionIds).allowed() } }
                    }.awaitAll()
                }
                batch.zip(results).forEach { (category, channels) ->
                    queue.removeFirst()
                    if (channels == null) {
                        queue.addLast(category)
                        failures++
                    } else {
                        channels.filterTo(ready) { seen.add(it.streamId) }
                    }
                }
            }
            if (ready.isEmpty() && failures > 0) throw IOException("Live channels failed to load")
            val page = List(minOf(pageSize, ready.size)) { ready.removeFirst() }
            page to (ready.isNotEmpty() || queue.isNotEmpty())
        }
    }

    /**
     * Every channel in [scope], to search by name. Kept in memory once built in full, until the
     * channels are invalidated. All countries are asked for in one request and not written to disk.
     */
    suspend fun searchIndex(scope: Scope): List<Channel> = searchLock.withLock {
        // An index from before an invalidation may be missing channels.
        val invalidations = LiveCatalog.invalidations
        if (invalidations != indexedAt) {
            searchIndexes.clear()
            indexedAt = invalidations
        }
        val chosen = selected()
        val key: Any = if (scope == Scope.ALL) Scope.ALL else chosen.toSet()
        val index = searchIndexes[key] ?: buildIndex(scope, chosen, key)
        if (AdultGate.unlocked.value) {
            index.everything
        } else {
            withContext(Dispatchers.Default) { index.allowed }
        }
    }

    /** Built of everything, hidden or not, so that the gate can change without asking again. */
    private suspend fun buildIndex(scope: Scope, chosen: List<String>, key: Any): SearchIndex {
        val categories = listedCategories()
        val regionIds = categories.regionIds()
        val hidden = categories.adultIds()
        return if (scope == Scope.ALL) {
            val streams = client.liveStreams()
            val everything = withContext(Dispatchers.Default) { streams.shown(regionIds) }
            SearchIndex(everything, hidden).also { searchIndexes[key] = it }
        } else {
            val wanted = categories.inRegions(chosen)
            val fallbacks = catalog.fallbacks
            val loaded = load(wanted, regionIds)
            SearchIndex(loaded.flatMap { it.second }.distinctBy { it.streamId }, hidden)
                // A partial or old index is used but not kept, so the next search tries again.
                .also {
                    if (loaded.size == wanted.size && catalog.fallbacks == fallbacks) {
                        searchIndexes[key] = it
                    }
                }
        }
    }

    /** Null when the channel has no guide, or it cannot be loaded. */
    suspend fun nowPlaying(channel: Channel, nowMs: Long = System.currentTimeMillis()): NowPlaying? {
        if (channel.epgChannelId.isNullOrBlank()) return null
        return attempt { Epg.select(client.shortEpg(channel.streamId), nowMs) }
    }

    /** Artwork for a programme, taken from the film or else the series of that name. */
    suspend fun backdropFor(title: String): String? {
        if (title.isBlank()) return null
        return attempt {
            tmdb.search(Kind.MOVIE, title, 1).titles.firstOrNull()?.backdropUrl
                ?: tmdb.search(Kind.SERIES, title, 1).titles.firstOrNull()?.backdropUrl
        }
    }

    /** The categories whose channels are to be kept out of sight: none once the gate is open. */
    suspend fun hiddenCategoryIds(): Set<String> =
        if (AdultGate.unlocked.value) emptySet() else listedCategories().adultIds()

    private suspend fun categories(): List<LiveCategory> = listedCategories().allowedCategories()

    /** Hidden ones too. */
    private suspend fun listedCategories(): List<LiveCategory> =
        catalog.categories().withoutSeparators()

    // Off the caller's thread, as these can be thousands of names and the caller is often the main one.
    private suspend fun List<LiveCategory>.allowedCategories(): List<LiveCategory> =
        if (AdultGate.unlocked.value) this
        else withContext(Dispatchers.Default) { filterNot { AdultFilter.isAdult(it.rawName) } }

    private suspend fun List<LiveCategory>.adultIds(): Set<String> =
        withContext(Dispatchers.Default) {
            filter { AdultFilter.isAdult(it.rawName) }.mapTo(HashSet()) { it.id }
        }

    private suspend fun List<Channel>.allowed(): List<Channel> =
        if (AdultGate.unlocked.value) this
        else withContext(Dispatchers.Default) { filterNot { AdultFilter.isAdult(it.name) } }

    private fun List<LiveCategory>.withoutSeparators(): List<LiveCategory> =
        filterNot { LiveNaming.isSeparator(it.rawName) }

    private fun selected(): List<String> = regions.invoke().ifEmpty { DEFAULT_LIVE_REGIONS }

    private fun LiveCategory.region(): String = LiveNaming.region(rawName).first

    private fun LiveCategory.contentType(): String =
        LiveNaming.contentType(LiveNaming.clean(LiveNaming.region(rawName).second))

    private fun List<LiveCategory>.regionIds(): Map<String, String> =
        associate { it.id to it.region() }

    private fun List<LiveCategory>.inRegions(regions: List<String>): List<LiveCategory> {
        val wanted = regions.toSet()
        return filter { it.region() in wanted }
    }

    /** Drops rows that are not channels and fills in the region, which stream rows lack. */
    private fun List<Channel>.shown(regionIds: Map<String, String>): List<Channel> =
        filterNot { LiveNaming.isSeparator(it.name) || isPlaceholder(it.name) }
            .distinctBy { it.streamId }
            .map { it.copy(region = regionIds[it.categoryId] ?: OTHER_REGION) }

    /** An empty pay-per-view slot. */
    private fun isPlaceholder(name: String): Boolean {
        val upper = name.trim().uppercase()
        return upper.startsWith("- NO EVENT") || "NO EVENT STREAMING" in upper
    }

    /** Takes from each region's categories in turn, loading no more of them than it needs. */
    private suspend fun sample(
        categories: List<LiveCategory>,
        regionIds: Map<String, String>,
        chosen: List<String>,
        channelsOf: suspend (String) -> List<Channel>,
    ): List<Channel> {
        val byRegion = categories.groupBy { it.region() }
        val queues = chosen.distinct().mapNotNull { byRegion[it] }
        val turns = (0 until (queues.maxOfOrNull { it.size } ?: 0))
            .flatMap { turn -> queues.mapNotNull { it.getOrNull(turn) } }
        val found = LinkedHashMap<Int, Channel>()
        for (category in turns) {
            if (found.size >= SECTION_LIMIT) break
            val channels = attempt { channelsOf(category.id).shown(regionIds).allowed() }
                ?: continue
            channels.filterNot { it.streamId in found }
                .take(minOf(SECTION_PER_CATEGORY, SECTION_LIMIT - found.size))
                .forEach { found[it.streamId] = it }
        }
        return found.values.toList()
    }

    /** The categories that loaded, with their channels. Throws if there were some and none did. */
    private suspend fun load(
        categories: List<LiveCategory>,
        regionIds: Map<String, String>,
    ): List<Pair<LiveCategory, List<Channel>>> {
        val loaded = categories.chunked(PARALLEL_FETCHES).flatMap { chunk ->
            coroutineScope {
                chunk.map { category ->
                    async {
                        attempt { catalog.channels(category.id).shown(regionIds) }
                            ?.let { category to it }
                    }
                }.awaitAll()
            }.filterNotNull()
        }
        if (loaded.isEmpty() && categories.isNotEmpty()) {
            throw IOException("Live channels failed to load")
        }
        return loaded
    }

    private class SearchIndex(val everything: List<Channel>, hidden: Set<String>) {
        // Worked out once, on first need: it is tens of thousands of names to go through.
        val allowed by lazy {
            everything.filterNot { it.categoryId in hidden || AdultFilter.isAdult(it.name) }
        }
    }

    /** Null if [block] failed in any way. Cancellation is not a failure and passes through. */
    private inline fun <T> attempt(block: () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The class only: provider messages and URLs can carry the password.
            Logger.getLogger(LiveRepository::class.java.name)
                .warning("Live load failed: ${e::class.simpleName}")
            null
        }
}
