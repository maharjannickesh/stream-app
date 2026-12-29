package com.nickesh.streamapp.services

import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.TitleSummary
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
class GenreViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val asked = mutableListOf<Int>()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun title(id: Int) = PlayableTitle(
        TitleSummary(id, Kind.MOVIE, "Title $id", null, null, null, emptyList(), null, null),
        emptyList(),
    )

    private fun page(vararg ids: Int, more: Boolean = true) = ids.map(::title) to more

    private fun viewModel(load: suspend (Int) -> Pair<List<PlayableTitle>, Boolean>) =
        GenreViewModel(Kind.MOVIE, 28) { kind, genre, number ->
            assertEquals(Kind.MOVIE, kind)
            assertEquals(28, genre)
            asked += number
            load(number)
        }

    private val GenreViewModel.ids get() = state.value.titles.map { it.summary.tmdbId }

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
    }

    @Test
    fun loadMorePastTheEndDoesNothing() = runTest(dispatcher) {
        val vm = viewModel { page(1, more = false) }
        runCurrent()

        vm.loadMore()
        runCurrent()
        assertEquals(listOf(1), asked)
    }

    @Test
    fun aTitleOnTwoPagesAppearsOnce() = runTest(dispatcher) {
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
            if (it == 2) gate.await()
            page(it)
        }
        runCurrent()

        vm.loadMore()
        vm.loadMore()
        runCurrent()
        vm.loadMore()
        assertTrue(vm.state.value.loading)
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(1, 2), asked)
        assertEquals(listOf(1, 2), vm.ids)
    }

    @Test
    fun aPageWithNothingNewGoesOnToTheNext() = runTest(dispatcher) {
        val vm = viewModel { if (it < 3) page() else page(7) }
        runCurrent()
        assertEquals(listOf(1, 2, 3), asked)
        assertEquals(listOf(7), vm.ids)
    }

    @Test
    fun givesUpAfterManyPagesWithNothingNew() = runTest(dispatcher) {
        val vm = viewModel { page() }
        runCurrent()
        assertEquals((1..10).toList(), asked)
        assertTrue(vm.state.value.atEnd)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun aThrownPageFailsAndRetryResumes() = runTest(dispatcher) {
        var broken = true
        val vm = viewModel {
            if (it == 2 && broken) throw IOException("offline")
            page(it)
        }
        runCurrent()
        vm.loadMore()
        runCurrent()
        assertTrue(vm.state.value.failed)
        assertFalse(vm.state.value.loading)
        assertEquals(listOf(1), vm.ids)

        // Only retry resumes, or scrolling would hammer a broken connection.
        vm.loadMore()
        runCurrent()
        assertEquals(listOf(1, 2), asked)

        broken = false
        vm.retry()
        runCurrent()
        assertFalse(vm.state.value.failed)
        assertEquals(listOf(1, 2), vm.ids)
        assertEquals(listOf(1, 2, 2), asked)
    }

    @Test
    fun cancellationIsNotAFailure() = runTest(dispatcher) {
        val vm = viewModel { throw CancellationException("gone") }
        runCurrent()
        assertFalse(vm.state.value.failed)
        assertFalse(vm.state.value.loading)
    }
}
