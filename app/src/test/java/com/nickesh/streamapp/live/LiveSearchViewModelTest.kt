package com.nickesh.streamapp.live

import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.data.Scope
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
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
    fun tearDown() = Dispatchers.resetMain()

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
    fun typingWaitsForTheDebounceAndLoadsTheIndexOnce() = runTest(dispatcher) {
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
        assertEquals(listOf(Scope.REGIONS), asked)
    }

    @Test
    fun allCountriesLoadsOnceAndSearchesTheWiderIndex() = runTest(dispatcher) {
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
        assertEquals(listOf(Scope.REGIONS, Scope.ALL), asked)
    }

    @Test
    fun typingWhileAllCountriesLoadsDoesNotStartItAgain() = runTest(dispatcher) {
        val wide = CompletableDeferred<Unit>()
        val vm = viewModel { scope ->
            wide.await()
            indexOf(scope)
        }
        vm.setScope(Scope.ALL)
        runCurrent()
        vm.onQuery("s")
        advanceTimeBy(500)
        vm.onQuery("")
        runCurrent()
        assertTrue(vm.state.value.loading)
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

    @Test
    fun anOlderQueryCannotOverwriteANewerOne() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val vm = viewModel { scope ->
            gate.await()
            indexOf(scope)
        }
        vm.onQuery("sky")
        advanceUntilIdle()
        vm.onQuery("bbc")
        advanceUntilIdle()
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals("bbc", vm.state.value.query)
        assertEquals(listOf(2), vm.ids)
        assertEquals(listOf(Scope.REGIONS), asked)
    }

    @Test
    fun cancellationIsNotAFailure() = runTest(dispatcher) {
        val vm = viewModel { throw CancellationException("gone") }
        vm.onQuery("sky")
        advanceUntilIdle()
        assertFalse(vm.state.value.failed)
    }
}
