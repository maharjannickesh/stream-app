package com.nickesh.streamapp.services

import androidx.lifecycle.viewModelScope
import com.nickesh.streamapp.data.BrowseCache
import com.nickesh.streamapp.data.CategoryHome
import com.nickesh.streamapp.data.GenreRail
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.TitleDetails
import com.nickesh.streamapp.data.TitleSummary
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val DAY_MS = 24 * 60 * 60 * 1000L

@OptIn(ExperimentalCoroutinesApi::class)
class CategoryViewModelTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var clock = 1000L
    private val dispatcher = StandardTestDispatcher()
    private val detailsAsked = mutableListOf<Int>()
    private var loads = 0
    private var refreshes = 0
    private var reduce = false
    /** Holds every details request open until completed. */
    private var detailsGate = CompletableDeferred(Unit)

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun title(id: Int) = PlayableTitle(
        TitleSummary(id, Kind.MOVIE, "Title $id", null, null, null, emptyList(), null, null),
        emptyList(),
    )

    private fun home(vararg hero: Int) = CategoryHome(
        hero.map(::title),
        listOf(GenreRail(28, "Action", listOf(title(100)))),
    )

    private fun cache() = BrowseCache(folder.root) { clock }

    /** Without a cache the page comes from the stream; [load] stands in for one that emits once. */
    private fun viewModel(
        stream: (suspend () -> Flow<CategoryHome>)? = null,
        refresh: suspend () -> CategoryHome = { awaitCancellation() },
        load: suspend () -> CategoryHome = { home(1, 2, 3) },
    ) = CategoryViewModel(
        kind = Kind.MOVIE,
        cache = cache(),
        stream = {
            flow {
                loads++
                if (stream != null) stream().collect { emit(it) } else emit(load())
            }
        },
        refreshHome = { refreshes++; refresh() },
        loadDetails = { id, _ ->
            detailsAsked += id
            detailsGate.await()
            TitleDetails(title(id).summary, null, null, null, null, emptyList())
        },
        reduceMotion = { reduce },
        advanceMs = 1000L,
        io = dispatcher,
    )

    private fun rail(id: Int, vararg titles: Int) = GenreRail(id, "Rail $id", titles.map(::title))

    private fun TestScope.outcomesOf(vm: CategoryViewModel): List<RefreshOutcome> {
        val seen = mutableListOf<RefreshOutcome>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.refreshResult.collect { seen += it }
        }
        return seen
    }

    /** True if the cache on disk was written at [at] or later. */
    private fun writtenSince(at: Long): Boolean =
        BrowseCache(folder.root) { at + DAY_MS }.read(Kind.MOVIE) != null

    /** Stands in for the screen: the slideshow only moves while something is watching it. */
    private fun TestScope.watch(vm: CategoryViewModel) {
        backgroundScope.launch { vm.heroIndex.collect() }
        runCurrent()
    }

    private fun TestScope.pass(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    @Test
    fun loadedHomeIsReady() = runTest(dispatcher) {
        val vm = viewModel()
        assertEquals(CategoryLoad.Loading, vm.state.value)
        runCurrent()
        assertEquals(CategoryLoad.Ready(home(1, 2, 3)), vm.state.value)
    }

    @Test
    fun emptyHomeIsFailed() = runTest(dispatcher) {
        val vm = viewModel { CategoryHome(emptyList(), emptyList()) }
        runCurrent()
        assertTrue(vm.state.value is CategoryLoad.Failed)
    }

    @Test
    fun throwingLoadIsFailed() = runTest(dispatcher) {
        val vm = viewModel { error("offline") }
        runCurrent()
        assertTrue(vm.state.value is CategoryLoad.Failed)
    }

    @Test
    fun retryLoadsAgain() = runTest(dispatcher) {
        var fail = true
        val vm = viewModel { if (fail) error("offline") else home(1) }
        runCurrent()
        fail = false
        vm.retry()
        assertEquals(CategoryLoad.Loading, vm.state.value)
        runCurrent()
        assertEquals(2, loads)
        assertEquals(CategoryLoad.Ready(home(1)), vm.state.value)
    }

    @Test
    fun stepHeroWrapsBothWays() = runTest(dispatcher) {
        val vm = viewModel()
        runCurrent()
        vm.stepHero(1)
        assertEquals(1, vm.heroIndex.value)
        vm.stepHero(1)
        vm.stepHero(1)
        assertEquals(0, vm.heroIndex.value)
        vm.stepHero(-1)
        assertEquals(2, vm.heroIndex.value)
    }

    @Test
    fun heroAdvancesOnItsOwn() = runTest(dispatcher) {
        val vm = viewModel()
        watch(vm)
        pass(1000)
        assertEquals(1, vm.heroIndex.value)
        pass(2000)
        assertEquals(0, vm.heroIndex.value)
    }

    @Test
    fun stepHeroRestartsTheTimer() = runTest(dispatcher) {
        val vm = viewModel()
        watch(vm)
        pass(900)
        vm.stepHero(1)
        pass(900)
        assertEquals(1, vm.heroIndex.value)
        pass(100)
        assertEquals(2, vm.heroIndex.value)
    }

    @Test
    fun reducedMotionDoesNotAdvance() = runTest(dispatcher) {
        reduce = true
        val vm = viewModel()
        watch(vm)
        pass(10_000)
        assertEquals(0, vm.heroIndex.value)
    }

    @Test
    fun heroDetailsAreNotAskedAgainWhileInFlight() = runTest(dispatcher) {
        detailsGate = CompletableDeferred()
        val vm = viewModel()
        runCurrent()
        // Away and back, so slides already being fetched come up again.
        vm.stepHero(1)
        vm.stepHero(-1)
        runCurrent()
        assertTrue(vm.details.value.isEmpty())
        detailsGate.complete(Unit)
        runCurrent()
        assertEquals(listOf(1, 2, 3), detailsAsked)
        assertEquals(setOf(1, 2, 3), vm.details.value.keys.map { it.second }.toSet())
    }

    @Test
    fun cachedPageShowsAtOnce_thenTheRefreshReplacesIt() = runTest(dispatcher) {
        cache().write(Kind.MOVIE, home(1, 2))
        val gate = CompletableDeferred<CategoryHome>()
        val vm = viewModel(refresh = { gate.await() })
        val outcomes = outcomesOf(vm)
        runCurrent()
        assertEquals(CategoryLoad.Ready(home(1, 2)), vm.state.value)
        assertEquals(1, refreshes)
        assertEquals(0, loads)
        assertEquals(listOf(1, 2), detailsAsked)
        gate.complete(home(3, 4))
        runCurrent()
        assertEquals(CategoryLoad.Ready(home(3, 4)), vm.state.value)
        assertEquals(home(3, 4), cache().read(Kind.MOVIE))
        assertTrue(outcomes.isEmpty()) // Nobody asked.
    }

    @Test
    fun coldLoadGrowsAsTheStreamEmits_thenCachesTheWholePage() = runTest(dispatcher) {
        val first = CategoryHome(listOf(title(1)), emptyList())
        val full = CategoryHome(listOf(title(1)), listOf(rail(28, 100)))
        val gate = CompletableDeferred<Unit>()
        val vm = viewModel(stream = { flow { emit(first); gate.await(); emit(full) } })
        runCurrent()
        assertEquals(CategoryLoad.Ready(first), vm.state.value)
        assertNull(cache().read(Kind.MOVIE))
        gate.complete(Unit)
        runCurrent()
        assertEquals(CategoryLoad.Ready(full), vm.state.value)
        assertEquals(full, cache().read(Kind.MOVIE))
        assertEquals(0, refreshes)
    }

    @Test
    fun streamThrowingPartWay_keepsWhatArrived_andDoesNotCacheIt() = runTest(dispatcher) {
        val vm = viewModel(stream = { flow { emit(home(1)); error("offline") } })
        runCurrent()
        assertEquals(CategoryLoad.Ready(home(1)), vm.state.value)
        assertNull(cache().read(Kind.MOVIE))
    }

    @Test
    fun laterRailsDoNotRestartTheSlideTimer() = runTest(dispatcher) {
        val first = CategoryHome(listOf(title(1), title(2)), emptyList())
        val gate = CompletableDeferred<Unit>()
        val vm = viewModel(stream = {
            flow { emit(first); gate.await(); emit(first.copy(rails = listOf(rail(28, 100)))) }
        })
        watch(vm)
        pass(900)
        gate.complete(Unit)
        pass(100)
        assertEquals(1, vm.heroIndex.value)
    }

    @Test
    fun refreshWithOtherTitles_isUpdated_andKeepsTheSlide() = runTest(dispatcher) {
        cache().write(Kind.MOVIE, home(1, 2))
        var result = home(1, 2)
        val vm = viewModel(refresh = { result })
        val outcomes = outcomesOf(vm)
        runCurrent()
        vm.stepHero(1) // Title 2.
        result = home(2, 5)
        vm.refresh()
        runCurrent()
        assertEquals(listOf(RefreshOutcome.UPDATED), outcomes)
        assertEquals(CategoryLoad.Ready(home(2, 5)), vm.state.value)
        assertEquals(0, vm.heroIndex.value)
        assertEquals(home(2, 5), cache().read(Kind.MOVIE))
    }

    @Test
    fun refreshWithTheSameTitles_isNoChanges_andStillAdvancesTheCache() = runTest(dispatcher) {
        cache().write(Kind.MOVIE, home(1, 2))
        val vm = viewModel(refresh = { home(1, 2) })
        val outcomes = outcomesOf(vm)
        runCurrent()
        clock = 5000
        vm.refresh()
        runCurrent()
        assertEquals(listOf(RefreshOutcome.NO_CHANGES), outcomes)
        assertTrue(writtenSince(5000))
    }

    private fun refreshThatDoesNotCount(refresh: suspend () -> CategoryHome) = runTest(dispatcher) {
        val good = CategoryHome(listOf(title(1)), listOf(rail(28, 100), rail(35, 200)))
        cache().write(Kind.MOVIE, good)
        clock = 5000
        val vm = viewModel(refresh = refresh)
        val outcomes = outcomesOf(vm)
        runCurrent() // The background refresh.
        vm.refresh()
        runCurrent()
        assertEquals(listOf(RefreshOutcome.FAILED), outcomes)
        assertEquals(CategoryLoad.Ready(good), vm.state.value)
        assertEquals(good, cache().read(Kind.MOVIE))
        assertFalse(writtenSince(5000))
    }

    @Test
    fun emptyRefreshIsFailed_andKeepsTheCache() =
        refreshThatDoesNotCount { CategoryHome(emptyList(), emptyList()) }

    @Test
    fun throwingRefreshIsFailed_andKeepsTheCache() = refreshThatDoesNotCount { error("offline") }

    @Test
    fun refreshMissingARailIsFailed_andKeepsTheCache() =
        refreshThatDoesNotCount { CategoryHome(listOf(title(1)), listOf(rail(28, 100))) }

    @Test
    fun refreshMissingTheHeroIsFailed_andKeepsTheCache() = refreshThatDoesNotCount {
        CategoryHome(emptyList(), listOf(rail(28, 100), rail(35, 200)))
    }

    @Test
    fun refreshDuringTheBackgroundOne_sharesIt() = runTest(dispatcher) {
        cache().write(Kind.MOVIE, home(1))
        val gate = CompletableDeferred<CategoryHome>()
        val vm = viewModel(refresh = { gate.await() })
        val outcomes = outcomesOf(vm)
        runCurrent()
        vm.refresh()
        vm.refresh()
        gate.complete(home(2))
        runCurrent()
        assertEquals(1, refreshes)
        assertEquals(listOf(RefreshOutcome.UPDATED), outcomes)
    }

    @Test
    fun refreshDuringTheColdLoad_waitsForIt() = runTest(dispatcher) {
        val gate = CompletableDeferred<CategoryHome>()
        val vm = viewModel(refresh = { home(1) }) { gate.await() }
        val outcomes = outcomesOf(vm)
        runCurrent()
        vm.refresh()
        runCurrent()
        assertEquals(0, refreshes)
        gate.complete(home(1))
        runCurrent()
        assertEquals(1, refreshes)
        assertEquals(listOf(RefreshOutcome.NO_CHANGES), outcomes)
    }

    @Test
    fun refreshRecoversAFailedPage() = runTest(dispatcher) {
        val vm = viewModel(refresh = { home(1) }) { error("offline") }
        val outcomes = outcomesOf(vm)
        runCurrent()
        vm.refresh()
        runCurrent()
        assertEquals(CategoryLoad.Ready(home(1)), vm.state.value)
        assertEquals(listOf(RefreshOutcome.UPDATED), outcomes)
    }

    @Test
    fun leavingMidRefresh_writesNothingAndReportsNothing() = runTest(dispatcher) {
        cache().write(Kind.MOVIE, home(1))
        val gate = CompletableDeferred<CategoryHome>()
        // Returns even though cancelled, as a blocking fetch would.
        val vm = viewModel(refresh = { withContext(NonCancellable) { gate.await() } })
        val outcomes = outcomesOf(vm)
        runCurrent()
        vm.refresh()
        runCurrent()
        vm.viewModelScope.cancel()
        clock = 5000
        gate.complete(home(2))
        runCurrent()
        assertEquals(CategoryLoad.Ready(home(1)), vm.state.value)
        assertEquals(home(1), cache().read(Kind.MOVIE))
        assertTrue(outcomes.isEmpty())
    }

    @Test
    fun `refreshing is on from a press until its outcome`() = runTest(dispatcher) {
        val gate = CompletableDeferred<CategoryHome>()
        val vm = viewModel(refresh = { gate.await() })
        runCurrent()
        assertFalse(vm.refreshing.value)

        vm.refresh()
        assertTrue(vm.refreshing.value)
        runCurrent()
        assertTrue(vm.refreshing.value)

        gate.complete(home(4))
        runCurrent()
        assertFalse(vm.refreshing.value)
        vm.viewModelScope.cancel()
    }
}
