package com.nickesh.streamapp.home

import com.nickesh.streamapp.data.HomeCache
import com.nickesh.streamapp.data.HomeContent
import com.nickesh.streamapp.data.HomeLoad
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.ProviderEntry
import com.nickesh.streamapp.data.ResumeStore
import com.nickesh.streamapp.data.TitleDetails
import com.nickesh.streamapp.data.TitleSummary
import com.nickesh.streamapp.data.movieResume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()
    private val loaded = CompletableDeferred<HomeLoad>()
    private val detailsAsked = mutableListOf<Int>()
    private var clock = 1000L

    /** The cache asks the time once per write, and on a read only when there is a file. */
    private var cacheClockReads = 0
    private val purged = mutableListOf<String>()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun cache() = HomeCache(folder.root) { cacheClockReads++; 5000L }

    private fun cacheHolding(content: HomeContent) = cache().also {
        it.write(content)
        cacheClockReads = 0
    }

    private fun title(id: Int) = PlayableTitle(
        TitleSummary(id, Kind.MOVIE, "Title $id", null, null, null, emptyList(), null, null),
        emptyList(),
    )

    private fun content(slides: List<Int>, popular: List<Int>) =
        HomeContent(slides.map(::title), popular.map(::title))

    private fun viewModel(
        cache: HomeCache,
        reduceMotion: () -> Boolean = { false },
    ) = HomeViewModel(
        loadHome = { loaded.await() },
        loadDetails = { id, _ ->
            detailsAsked += id
            TitleDetails(title(id).summary, null, null, null, null, emptyList())
        },
        cache = cache,
        resumeStore = ResumeStore(folder.root),
        reduceMotion = reduceMotion,
        now = { clock },
        io = dispatcher,
        purgeSubtitles = { purged += it },
    )

    private fun TestScope.loadsOf(vm: HomeViewModel): List<HomeLoad> {
        val seen = mutableListOf<HomeLoad>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.load.toList(seen) }
        return seen
    }

    private val old = content(slides = listOf(1, 2), popular = listOf(10, 11, 12, 13))

    @Test
    fun resumeItems_areReadAtStart_andAgainWhenHomeIsWatchedAgain() = runTest(dispatcher) {
        val store = ResumeStore(folder.root)
        fun movie(id: Int) = movieResume(title(id).summary, ProviderEntry(id, Kind.MOVIE, "M", id, null, null, null, null))
            .copy(positionMs = 500, durationMs = 1_000, updatedAt = id.toLong())
        store.upsert(movie(1))
        val vm = viewModel(cache())
        runCurrent()
        assertEquals(listOf(movie(1)), vm.resumeItems.value)

        store.upsert(movie(2)) // Watched while away.
        val home = backgroundScope.launch { vm.state.collect {} }
        runCurrent()
        home.cancel()

        assertEquals(listOf(movie(2), movie(1)), vm.resumeItems.value)
    }

    @Test
    fun removeFromContinue_dropsTheTitle_fromTheListAndTheStore() = runTest(dispatcher) {
        val store = ResumeStore(folder.root)
        fun movie(id: Int) = movieResume(title(id).summary, ProviderEntry(id, Kind.MOVIE, "M", id, null, null, null, null))
            .copy(positionMs = 500, durationMs = 1_000, updatedAt = id.toLong())
        store.upsert(movie(1))
        store.upsert(movie(2))
        val vm = viewModel(cache())
        runCurrent()

        vm.removeFromContinue(movie(2).key)
        runCurrent()

        assertEquals(listOf(movie(1)), vm.resumeItems.value)
        assertEquals(listOf(movie(1)), store.inProgress())
    }

    @Test
    fun removeFromContinue_purgesTheSubtitlesOfThatTitleOnly() = runTest(dispatcher) {
        val vm = viewModel(cache())
        runCurrent()

        vm.removeFromContinue("movie-2")
        runCurrent()

        assertEquals(listOf("movie-2"), purged)
    }

    @Test
    fun cachePresent_emitsReadyImmediately_noLoading() = runTest(dispatcher) {
        val vm = viewModel(cacheHolding(old))
        val seen = loadsOf(vm)
        advanceUntilIdle() // loadHome is still pending.
        assertEquals(listOf(HomeLoad.Loading, HomeLoad.Ready(old)), seen)
        assertEquals(2, vm.state.value.slideCount)
        assertEquals(4, vm.state.value.popularCount)
        assertEquals(listOf(1, 2), detailsAsked)
    }

    @Test
    fun motionReduced_isKnownWhileStillLoading() = runTest(dispatcher) {
        val vm = viewModel(cache(), reduceMotion = { true })
        runCurrent()
        assertEquals(HomeLoad.Loading, vm.load.value)
        assertEquals(true, vm.motionReduced)
    }

    @Test
    fun cacheAbsent_showsLoadingThenReady_writesCache() = runTest(dispatcher) {
        val vm = viewModel(cache())
        val seen = loadsOf(vm)
        advanceUntilIdle()
        assertEquals(HomeLoad.Loading, vm.load.value)
        loaded.complete(HomeLoad.Ready(old))
        advanceUntilIdle()
        assertEquals(listOf(HomeLoad.Loading, HomeLoad.Ready(old)), seen)
        assertEquals(1, cacheClockReads)
        assertEquals(old, cache().read())
    }

    @Test
    fun cacheAbsent_emptyHome_isShownButNotCached() = runTest(dispatcher) {
        val vm = viewModel(cache())
        val empty = content(slides = emptyList(), popular = emptyList())
        loaded.complete(HomeLoad.Ready(empty))
        advanceUntilIdle()
        assertEquals(HomeLoad.Ready(empty), vm.load.value)
        assertEquals(0, cacheClockReads)
        assertEquals(null, cache().read())
    }

    @Test
    fun refreshReady_swapsListsLive() = runTest(dispatcher) {
        val vm = viewModel(cacheHolding(old))
        advanceUntilIdle()
        vm.send(HomeEvent.SlideStep(1, clock)) // Slide 2.
        vm.send(HomeEvent.Focus(Zone.ROW, thumb = 2, nowMs = clock)) // Title 12.
        val fresh = content(slides = listOf(2, 3), popular = listOf(12, 10, 14))
        clock = 2000
        loaded.complete(HomeLoad.Ready(fresh))
        advanceUntilIdle()
        assertEquals(HomeLoad.Ready(fresh), vm.load.value)
        assertEquals(fresh, cache().read())
        val state = vm.state.value
        assertEquals(Zone.ROW, state.zone)
        assertEquals(0, state.slide)
        assertEquals(0, state.thumb)
        assertEquals(3, state.popularCount)
        assertEquals(2000L, state.thumbFocusedAtMs)
        assertEquals(listOf(1, 2, 3), detailsAsked)
    }

    @Test
    fun refreshReady_focusedTitleGone_keepsItsPosition_andFetchesForTheOpenPanel() =
        runTest(dispatcher) {
            val vm = viewModel(cacheHolding(old))
            advanceUntilIdle()
            vm.send(HomeEvent.Focus(Zone.ROW, thumb = 3, nowMs = clock))
            clock += DWELL_MS
            vm.send(HomeEvent.Tick(clock))
            advanceUntilIdle()
            loaded.complete(HomeLoad.Ready(content(slides = listOf(1, 2), popular = listOf(20, 21))))
            advanceUntilIdle()
            assertEquals(1, vm.state.value.thumb)
            assertEquals(true, vm.state.value.panelOpen)
            assertEquals(listOf(1, 2, 13, 21), detailsAsked)
        }

    @Test
    fun refreshUnchanged_leavesTheDwellRunning() = runTest(dispatcher) {
        val vm = viewModel(cacheHolding(old))
        advanceUntilIdle()
        vm.send(HomeEvent.Focus(Zone.ROW, thumb = 1, nowMs = clock))
        clock = 2000
        loaded.complete(HomeLoad.Ready(old))
        advanceUntilIdle()
        assertEquals(1000L, vm.state.value.thumbFocusedAtMs)
    }

    @Test
    fun refreshOfOnlyTheScreensaverTitles_isKept_andLeavesTheDwellRunning() = runTest(dispatcher) {
        val vm = viewModel(cacheHolding(old))
        advanceUntilIdle()
        vm.send(HomeEvent.Focus(Zone.ROW, thumb = 1, nowMs = clock))
        clock = 2000
        val fresh = old.copy(screensaverTitles = listOf(title(30)))
        loaded.complete(HomeLoad.Ready(fresh))
        advanceUntilIdle()
        assertEquals(HomeLoad.Ready(fresh), vm.load.value)
        assertEquals(fresh, cache().read())
        assertEquals(1000L, vm.state.value.thumbFocusedAtMs)
    }

    @Test
    fun refreshFailed_keepsCachedContent() = runTest(dispatcher) {
        val vm = viewModel(cacheHolding(old))
        advanceUntilIdle()
        loaded.complete(HomeLoad.Failed("offline"))
        advanceUntilIdle()
        assertEquals(HomeLoad.Ready(old), vm.load.value)
        assertEquals(old, cache().read())
    }

    @Test
    fun refreshEmpty_keepsCachedContent_andDoesNotWriteTheCache() = runTest(dispatcher) {
        val vm = viewModel(cacheHolding(old))
        advanceUntilIdle()
        loaded.complete(HomeLoad.Ready(content(slides = emptyList(), popular = emptyList())))
        advanceUntilIdle()
        assertEquals(HomeLoad.Ready(old), vm.load.value)
        // The one is the age check of the first read.
        assertEquals(1, cacheClockReads)
        assertEquals(old, cache().read())
    }
}
