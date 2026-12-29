package com.nickesh.streamapp.services

import com.nickesh.streamapp.data.CategoryHome
import com.nickesh.streamapp.data.GenreRail
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.TitleDetails
import com.nickesh.streamapp.data.TitleSummary
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CategoryViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val detailsAsked = mutableListOf<Int>()
    private var loads = 0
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

    private fun viewModel(load: suspend () -> CategoryHome = { home(1, 2, 3) }) = CategoryViewModel(
        kind = Kind.MOVIE,
        load = { loads++; load() },
        loadDetails = { id, _ ->
            detailsAsked += id
            detailsGate.await()
            TitleDetails(title(id).summary, null, null, null, null, emptyList())
        },
        reduceMotion = { reduce },
        advanceMs = 1000L,
    )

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
}
