package com.nickesh.streamapp.live

import com.nickesh.streamapp.data.Channel
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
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
class LiveGridViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val asked = mutableListOf<Int>()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun channel(id: Int) = Channel(id, "CH $id", null, null, "1", "US", false)

    private fun page(vararg ids: Int, more: Boolean = true) = ids.map(::channel) to more

    private fun viewModel(load: suspend (Int) -> Pair<List<Channel>, Boolean>) =
        LiveGridViewModel { number ->
            // Pages count from 1; the repository rejects 0.
            assertTrue(number >= 1)
            asked += number
            load(number)
        }

    private val LiveGridViewModel.ids get() = state.value.channels.map { it.streamId }

    @Test
    fun loadsPageOneThenAppendsAndStopsAtTheEnd() = runTest(dispatcher) {
        val vm = viewModel { if (it == 1) page(1, 2) else page(3, more = false) }
        runCurrent()
        assertEquals(listOf(1, 2), vm.ids)
        assertFalse(vm.state.value.atEnd)

        vm.loadMore()
        runCurrent()
        assertEquals(listOf(1, 2, 3), vm.ids)
        assertTrue(vm.state.value.atEnd)
        assertFalse(vm.state.value.loading)

        vm.loadMore()
        runCurrent()
        assertEquals(listOf(1, 2), asked)
    }

    @Test
    fun aChannelOnTwoPagesAppearsOnce() = runTest(dispatcher) {
        val vm = viewModel { if (it == 1) page(1, 2) else page(2, 3) }
        runCurrent()

        vm.loadMore()
        runCurrent()
        assertEquals(listOf(1, 2, 3), vm.ids)
    }

    @Test
    fun loadMoreWhileLoadingDoesNotLoadTwice() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val vm = viewModel {
            gate.await()
            page(it)
        }
        runCurrent()

        vm.loadMore()
        runCurrent()
        assertTrue(vm.state.value.loading)
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(1), asked)
    }

    @Test
    fun pagesWithNothingNewArePassedOverButNotForever() = runTest(dispatcher) {
        val vm = viewModel { page() }
        runCurrent()
        assertEquals((1..10).toList(), asked)
        assertTrue(vm.state.value.atEnd)
    }

    @Test
    fun aThrownPageFailsAndRetryResumes() = runTest(dispatcher) {
        var broken = true
        val vm = viewModel {
            if (broken) throw IOException("offline")
            page(it)
        }
        runCurrent()
        assertTrue(vm.state.value.failed)
        assertFalse(vm.state.value.loading)

        vm.loadMore()
        runCurrent()
        assertEquals(listOf(1), asked)

        broken = false
        vm.retry()
        runCurrent()
        assertFalse(vm.state.value.failed)
        assertEquals(listOf(1), vm.ids)
        assertEquals(listOf(1, 1), asked)
    }

    @Test
    fun cancellationIsNotAFailure() = runTest(dispatcher) {
        val vm = viewModel { throw CancellationException("gone") }
        runCurrent()
        assertFalse(vm.state.value.failed)
        assertFalse(vm.state.value.loading)
    }
}
