package com.nickesh.streamapp.live

import com.nickesh.streamapp.data.AdultGate
import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.data.GATE_CONFIRMATION
import com.nickesh.streamapp.data.Scope
import java.io.IOException
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveSearchViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val asked = mutableListOf<Scope>()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() {
        AdultGate.hide()
        Dispatchers.resetMain()
    }

    private fun channel(id: Int, name: String) =
        Channel(id, name, null, null, "c", "UK", false)

    private val mine = listOf(channel(1, "SKY News"), channel(2, "BBC One"), channel(3, "Sky Sports"))
    private val all = mine + channel(4, "DE Sky Cinema")

    private fun indexOf(scope: Scope) = if (scope == Scope.ALL) all else mine

    private fun viewModel(load: suspend (Scope) -> List<Channel> = ::indexOf) =
        LiveSearchViewModel(
            index = { scope ->
                asked += scope
                load(scope)
            },
            debounceMs = 180,
            compute = dispatcher,
        )

    private val LiveSearchViewModel.ids get() = state.value.channels.map { it.streamId }

    @Test
    fun nothingIsLoadedUntilSomethingIsAsked() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onQuery("")
        vm.onQuery("  ")
        advanceUntilIdle()
        assertTrue(asked.isEmpty())
        assertTrue(vm.ids.isEmpty())
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun matchesByNameIgnoringCaseAndAnEmptyQueryShowsNothing() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onQuery("sky")
        advanceUntilIdle()
        assertEquals(listOf(1, 3), vm.ids)
        assertFalse(vm.state.value.loading)

        vm.onQuery("")
        advanceUntilIdle()
        assertTrue(vm.ids.isEmpty())
        assertEquals("", vm.state.value.query)
        assertEquals(listOf(Scope.REGIONS), asked)
    }

    @Test
    fun typingWaitsForTheDebounceAndAsksOnce() = runTest(dispatcher) {
        val vm = viewModel()
        listOf("s", "sk", "sky").forEach {
            vm.onQuery(it)
            advanceTimeBy(100)
        }
        assertTrue(asked.isEmpty())
        assertTrue(vm.state.value.loading)

        advanceUntilIdle()
        vm.onQuery("bbc")
        advanceUntilIdle()
        assertEquals(listOf(2), vm.ids)
        // Asked again: a finished index is not kept here.
        assertEquals(listOf(Scope.REGIONS, Scope.REGIONS), asked)
    }

    @Test
    fun allCountriesSearchesTheWiderIndex() = runTest(dispatcher) {
        val wide = CompletableDeferred<Unit>()
        val vm = viewModel { scope ->
            if (scope == Scope.ALL) wide.await()
            indexOf(scope)
        }
        vm.onQuery("sky")
        advanceUntilIdle()

        vm.setScope(Scope.ALL)
        runCurrent()
        assertTrue(vm.state.value.loading)
        assertTrue(vm.ids.isEmpty())
        assertEquals(Scope.ALL, vm.state.value.scope)

        wide.complete(Unit)
        advanceUntilIdle()
        assertFalse(vm.state.value.loading)
        assertEquals(listOf(1, 3, 4), vm.ids)

        vm.setScope(Scope.ALL)
        vm.setScope(Scope.REGIONS)
        advanceUntilIdle()
        assertEquals(listOf(1, 3), vm.ids)
        vm.setScope(Scope.ALL)
        advanceUntilIdle()
        assertEquals(listOf(1, 3, 4), vm.ids)
        // Setting the scope it already has asks for nothing.
        assertEquals(listOf(Scope.REGIONS, Scope.ALL, Scope.REGIONS, Scope.ALL), asked)
    }

    @Test
    fun allCountriesIsNotAskedForWithoutAQuery() = runTest(dispatcher) {
        val vm = viewModel()
        vm.setScope(Scope.ALL)
        advanceUntilIdle()
        assertTrue(asked.isEmpty())
        assertFalse(vm.state.value.loading)

        vm.onQuery("sky")
        advanceUntilIdle()
        vm.onQuery("")
        vm.setScope(Scope.REGIONS)
        vm.setScope(Scope.ALL)
        advanceUntilIdle()
        assertEquals(listOf(Scope.ALL), asked)
    }

    @Test
    fun typingWhileAllCountriesLoadsDoesNotStartItAgain() = runTest(dispatcher) {
        val wide = CompletableDeferred<Unit>()
        val vm = viewModel { scope ->
            wide.await()
            indexOf(scope)
        }
        vm.setScope(Scope.ALL)
        vm.onQuery("s")
        advanceTimeBy(500)
        vm.onQuery("")
        runCurrent()
        assertFalse(vm.state.value.loading)
        vm.onQuery("sky")
        advanceTimeBy(500)

        wide.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(1, 3, 4), vm.ids)
        assertEquals(listOf(Scope.ALL), asked)
    }

    @Test
    fun aFailedAllCountriesLoadCanBeRetried() = runTest(dispatcher) {
        var broken = true
        val vm = viewModel { scope ->
            if (scope == Scope.ALL && broken) throw IOException("offline")
            indexOf(scope)
        }
        vm.onQuery("sky")
        advanceUntilIdle()
        vm.setScope(Scope.ALL)
        advanceUntilIdle()
        assertTrue(vm.state.value.failed)
        assertFalse(vm.state.value.loading)
        assertTrue(vm.ids.isEmpty())

        broken = false
        vm.retry()
        assertFalse(vm.state.value.failed)
        assertTrue(vm.state.value.loading)
        advanceUntilIdle()
        assertFalse(vm.state.value.failed)
        assertEquals(listOf(1, 3, 4), vm.ids)
        assertEquals(listOf(Scope.REGIONS, Scope.ALL, Scope.ALL), asked)
    }

    @Test
    fun aLoadThatFailsWithNobodyWaitingIsTriedAgain() = runTest(dispatcher) {
        val first = CompletableDeferred<Unit>()
        val vm = viewModel { scope ->
            if (asked.size == 1) {
                first.await()
                throw IOException("offline")
            }
            indexOf(scope)
        }
        vm.onQuery("sky")
        advanceUntilIdle()
        vm.onQuery("skyy")
        vm.onQuery("")
        first.complete(Unit)
        advanceUntilIdle()

        vm.onQuery("sky")
        advanceUntilIdle()
        assertFalse(vm.state.value.failed)
        assertEquals(listOf(1, 3), vm.ids)
    }

    /** Holds what it is given until the test runs it, in whatever order it likes. */
    private class Held : CoroutineDispatcher() {
        val blocks = mutableListOf<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            blocks += block
        }
    }

    @Test
    fun anOlderQueryCannotOverwriteANewerOne() = runTest(dispatcher) {
        val held = Held()
        val vm = LiveSearchViewModel(index = ::indexOf, debounceMs = 180, compute = held)
        val seen = mutableListOf<List<Int>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.state.collect { state -> seen += state.channels.map { it.streamId } }
        }
        vm.onQuery("sky")
        advanceUntilIdle()
        vm.onQuery("bbc")
        advanceUntilIdle()
        assertEquals(2, held.blocks.size)
        seen.clear()

        // The newer filter finishes first, and the older one last.
        held.blocks[1].run()
        advanceUntilIdle()
        held.blocks[0].run()
        advanceUntilIdle()

        assertEquals("bbc", vm.state.value.query)
        assertEquals(listOf(2), vm.ids)
        assertFalse(listOf(1, 3) in seen)
    }

    @Test
    fun aPartialIndexIsNotKept() = runTest(dispatcher) {
        // As the repository does when some categories fail: a short list first, all of it later.
        val vm = viewModel { if (asked.size == 1) mine.take(1) else mine }
        vm.onQuery("sk")
        advanceUntilIdle()
        assertEquals(listOf(1), vm.ids)
        vm.onQuery("sky")
        advanceUntilIdle()
        assertEquals(listOf(1, 3), vm.ids)
    }

    @Test
    fun manyMatchesAreCutToTwoHundredWithTheDefaultRegionsFirst() = runTest(dispatcher) {
        val many = (1..300).map { Channel(it, "Sky $it", null, null, "c", "DE", false) } +
            channel(900, "Sky UK") + Channel(901, "Sky US", null, null, "c", "US", false)
        val vm = viewModel { many }
        vm.onQuery("sky")
        advanceUntilIdle()
        assertEquals(200, vm.ids.size)
        assertEquals(listOf(901, 900, 1, 2), vm.ids.take(4))
    }

    private fun sky(id: Int, region: String) =
        Channel(id, "Sky $id", null, null, "c", region, false)

    private fun choosing(chosen: List<String>, found: List<Channel>) = LiveSearchViewModel(
        index = { found },
        regions = { chosen },
        debounceMs = 180,
        compute = dispatcher,
    )

    @Test
    fun chosenRegionsComeFirstInTheirOrderAndSurviveTheCap() = runTest(dispatcher) {
        val many = (1..300).map { sky(it, "US") } + sky(900, "UK") + sky(901, "CA")
        val vm = choosing(listOf("CA", "UK"), many)
        vm.onQuery("sky")
        advanceUntilIdle()
        assertEquals(200, vm.ids.size)
        assertEquals(listOf(901, 900, 1, 2), vm.ids.take(4))
    }

    @Test
    fun noChosenRegionsMeansTheDefaultOrder() = runTest(dispatcher) {
        val vm = choosing(emptyList(), listOf(sky(1, "CA"), sky(2, "UK"), sky(3, "US")))
        vm.onQuery("sky")
        advanceUntilIdle()
        assertEquals(listOf(3, 2, 1), vm.ids)
    }

    @Test
    fun aCancelledLoadIsNotAFailureAndDoesNotWedgeTheNextSearch() = runTest(dispatcher) {
        val vm = viewModel {
            if (asked.size == 1) throw CancellationException("gone")
            mine
        }
        vm.onQuery("sk")
        advanceUntilIdle()
        assertFalse(vm.state.value.failed)
        assertFalse(vm.state.value.loading)

        vm.onQuery("sky")
        advanceUntilIdle()
        assertEquals(listOf(1, 3), vm.ids)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun aSecretPhraseFlipsTheGateInsteadOfSearching() = runTest(dispatcher) {
        val vm = viewModel()
        val notices = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.notices.toList(notices)
        }
        vm.setScope(Scope.ALL)
        vm.onQuery("i love boobie")
        vm.onQuery(" I Love  Boobies ")
        advanceUntilIdle()

        assertTrue(AdultGate.unlocked.value)
        // The chosen scope is not part of the search that was typed.
        assertEquals(LiveSearchState(scope = Scope.ALL), vm.state.value)
        assertTrue(asked.isEmpty())
        assertEquals(listOf(GATE_CONFIRMATION), notices)

        vm.onQuery("i hate boobies")
        advanceUntilIdle()

        assertFalse(AdultGate.unlocked.value)
        assertTrue(asked.isEmpty())
        assertEquals(listOf(GATE_CONFIRMATION, GATE_CONFIRMATION), notices)
    }

    @Test
    fun aGateChangeSearchesAgain() = runTest(dispatcher) {
        val vm = viewModel { if (AdultGate.unlocked.value) all else mine }
        vm.onQuery("sky")
        advanceUntilIdle()

        AdultGate.reveal()
        advanceUntilIdle()
        assertEquals(listOf(1, 3, 4), vm.ids)

        AdultGate.hide()
        advanceUntilIdle()
        assertEquals(listOf(1, 3), vm.ids)
        assertEquals("sky", vm.state.value.query)
    }
}
