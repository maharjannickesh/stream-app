package com.nickesh.streamapp.live

import com.nickesh.streamapp.data.AdultGate
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveLoadViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() {
        AdultGate.hide()
        Dispatchers.resetMain()
    }

    @Test
    fun aFailedLoadCanBeRetried() = runTest(dispatcher) {
        var broken = true
        var calls = 0
        val vm = LiveLoadViewModel {
            calls++
            if (broken) throw IOException("offline")
            "value"
        }
        assertEquals(Loaded.Loading, vm.state.value)
        vm.retry()
        runCurrent()
        assertEquals(Loaded.Failed, vm.state.value)
        assertEquals(1, calls)

        broken = false
        vm.retry()
        assertEquals(Loaded.Loading, vm.state.value)
        runCurrent()
        assertEquals(Loaded.Ready("value"), vm.state.value)
    }

    @Test
    fun aGateChangeLoadsAgainAndNeverLeavesTheRevealedValueUp() = runTest(dispatcher) {
        val vm = LiveLoadViewModel { if (AdultGate.unlocked.value) "all" else "clean" }
        runCurrent()

        AdultGate.reveal()
        runCurrent()
        assertEquals(Loaded.Ready("all"), vm.state.value)

        AdultGate.hide()
        runCurrent()
        assertEquals(Loaded.Ready("clean"), vm.state.value)
    }

    @Test
    fun aLoadFromBeforeTheGateChangedIsDropped() = runTest(dispatcher) {
        val late = CompletableDeferred<Unit>()
        var calls = 0
        val vm = LiveLoadViewModel {
            if (++calls == 1) {
                // Deaf to cancellation, so the old result does arrive.
                withContext(NonCancellable) { late.await() }
                "old"
            } else {
                "new"
            }
        }
        runCurrent()
        AdultGate.reveal()
        runCurrent()
        late.complete(Unit)
        runCurrent()
        assertEquals(Loaded.Ready("new"), vm.state.value)
    }
}
