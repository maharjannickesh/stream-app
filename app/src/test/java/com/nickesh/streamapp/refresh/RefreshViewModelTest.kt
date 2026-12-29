package com.nickesh.streamapp.refresh

import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.ProviderEntry
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RefreshViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    private val catalog = listOf(ProviderEntry(1, Kind.MOVIE, "Title", null, null, "mp4", null, null))
    private val calls = mutableListOf<String>()
    private val logged = mutableListOf<String>()
    private val rebuiltWith = mutableListOf<List<ProviderEntry>>()
    private var emitted = 0
    private val outcomes = mutableListOf<ManualOutcome>()

    private var onCatalog: suspend () -> List<ProviderEntry> = { catalog }
    private var onLive: suspend () -> Unit = {}

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(): RefreshViewModel {
        val vm = RefreshViewModel(
            refreshCatalog = { calls += "catalog"; onCatalog() },
            rebuildIndex = { calls += "rebuild"; rebuiltWith += it },
            refreshLive = { calls += "live"; onLive() },
            now = { 42L },
            log = { logged += it },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.refreshed.collect { emitted++ }
        }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.manualOutcome.collect { outcomes += it }
        }
        return vm
    }

    @Test
    fun refresh_success_runsStepsInOrder_thenDone_andEmitsRefreshed() = runTest(dispatcher) {
        val vm = viewModel()
        assertEquals(RefreshState.Idle, vm.state.value)

        vm.refresh()
        assertEquals(RefreshState.Refreshing, vm.state.value)
        advanceUntilIdle()

        assertEquals(listOf("catalog", "rebuild", "live"), calls)
        assertEquals(listOf(catalog), rebuiltWith)
        assertEquals(RefreshState.Done(42L), vm.state.value)
        assertEquals(1, emitted)
    }

    @Test
    fun refresh_isSingleFlight() = runTest(dispatcher) {
        val gate = CompletableDeferred<List<ProviderEntry>>()
        onCatalog = { gate.await() }
        val vm = viewModel()

        repeat(3) {
            vm.refresh()
            advanceUntilIdle()
        }
        assertEquals(listOf("catalog"), calls)

        gate.complete(catalog)
        advanceUntilIdle()
        assertEquals(listOf("catalog", "rebuild", "live"), calls)

        // The guard only covers the run in flight.
        vm.refresh()
        advanceUntilIdle()
        assertEquals(2, calls.count { it == "catalog" })
    }

    @Test
    fun refresh_catalogFailure_endsFailed_andDoesNotRebuild() = runTest(dispatcher) {
        onCatalog = { throw IOException("http://host.example/user/secret") }
        val vm = viewModel()

        vm.refresh()
        advanceUntilIdle()

        assertEquals(listOf("catalog"), calls)
        assertEquals(RefreshState.Failed, vm.state.value)
        assertEquals(0, emitted)
        assertEquals(listOf("Refresh failed: IOException"), logged)
    }

    @Test
    fun refresh_emptyCatalog_doesNotRebuild_endsFailed() = runTest(dispatcher) {
        onCatalog = { emptyList() }
        val vm = viewModel()

        vm.refresh()
        advanceUntilIdle()

        assertEquals(listOf("catalog"), calls)
        assertEquals(RefreshState.Failed, vm.state.value)
        assertEquals(0, emitted)
    }

    @Test
    fun refresh_liveFailure_stillEndsDone() = runTest(dispatcher) {
        onLive = { throw IOException("http://host.example/user/secret") }
        val vm = viewModel()

        vm.refresh()
        advanceUntilIdle()

        assertEquals(RefreshState.Done(42L), vm.state.value)
        assertEquals(1, emitted)
        assertEquals(listOf("Live refresh failed: IOException"), logged)
    }

    @Test
    fun refresh_cancellation_isNotMarkedFailed() = runTest(dispatcher) {
        onCatalog = { throw CancellationException() }
        val vm = viewModel()

        vm.refresh()
        advanceUntilIdle()

        assertNotEquals(RefreshState.Failed, vm.state.value)
        assertEquals(RefreshState.Idle, vm.state.value)
        assertEquals(listOf("catalog"), calls)
        assertEquals(0, emitted)

        // A cancelled run must not leave the single-flight guard shut.
        onCatalog = { catalog }
        vm.refresh()
        advanceUntilIdle()
        assertEquals(RefreshState.Done(42L), vm.state.value)
    }

    @Test
    fun refresh_liveCancellation_isRethrown_notDone() = runTest(dispatcher) {
        onLive = { throw CancellationException() }
        val vm = viewModel()

        vm.refresh()
        advanceUntilIdle()

        assertEquals(RefreshState.Idle, vm.state.value)
        assertEquals(0, emitted)
    }

    @Test
    fun manualRefresh_success_reportsStartedThenDone() = runTest(dispatcher) {
        val vm = viewModel()

        vm.refresh(manual = true)
        advanceUntilIdle()

        assertEquals(listOf(ManualOutcome.Started, ManualOutcome.Done), outcomes)
        assertEquals(RefreshState.Done(42L), vm.state.value)
    }

    @Test
    fun automaticRefresh_success_reportsNoOutcome_butStillUpdates() = runTest(dispatcher) {
        val vm = viewModel()

        vm.refresh()
        advanceUntilIdle()

        assertEquals(emptyList<ManualOutcome>(), outcomes)
        assertEquals(RefreshState.Done(42L), vm.state.value)
        assertEquals(1, emitted)
        assertEquals(1, vm.generation)
    }

    @Test
    fun manualRefresh_catalogFailure_reportsFailed() = runTest(dispatcher) {
        onCatalog = { throw IOException() }
        val vm = viewModel()

        vm.refresh(manual = true)
        advanceUntilIdle()

        assertEquals(listOf(ManualOutcome.Started, ManualOutcome.Failed), outcomes)
        assertEquals(RefreshState.Failed, vm.state.value)
    }

    @Test
    fun manualRefresh_emptyCatalog_reportsFailed() = runTest(dispatcher) {
        onCatalog = { emptyList() }
        val vm = viewModel()

        vm.refresh(manual = true)
        advanceUntilIdle()

        assertEquals(listOf(ManualOutcome.Started, ManualOutcome.Failed), outcomes)
    }

    @Test
    fun automaticRefresh_failure_reportsNoOutcome() = runTest(dispatcher) {
        onCatalog = { throw IOException() }
        val vm = viewModel()

        vm.refresh()
        advanceUntilIdle()

        assertEquals(emptyList<ManualOutcome>(), outcomes)
        assertEquals(RefreshState.Failed, vm.state.value)
    }

    @Test
    fun shouldRefreshOnResume_nullAge_false_andAtOrOverThreshold_true() {
        assertFalse(shouldRefreshOnResume(null, 100L))
        assertFalse(shouldRefreshOnResume(0L, 100L))
        assertFalse(shouldRefreshOnResume(99L, 100L))
        assertTrue(shouldRefreshOnResume(100L, 100L))
        assertTrue(shouldRefreshOnResume(101L, 100L))
        // The clock moved back since the cache was written.
        assertTrue(shouldRefreshOnResume(-1L, 100L))
    }
}
