package com.nickesh.streamapp.services

import com.nickesh.streamapp.data.AdultGate
import com.nickesh.streamapp.data.GATE_CONFIRMATION
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.TitleSummary
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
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
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val asked = mutableListOf<Pair<String, Int>>()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() {
        AdultGate.hide()
        Dispatchers.resetMain()
    }

    private fun title(id: Int) = PlayableTitle(
        TitleSummary(id, Kind.MOVIE, "Title $id", null, null, null, emptyList(), null, null),
        emptyList(),
    )

    private fun page(vararg ids: Int, more: Boolean = true) = ids.map(::title) to more

    private fun viewModel(load: suspend (String, Int) -> Pair<List<PlayableTitle>, Boolean>) =
        SearchViewModel(
            Kind.MOVIE,
            { kind, query, number ->
                assertEquals(Kind.MOVIE, kind)
                asked += query to number
                load(query, number)
            },
            debounceMs = 300,
        )

    private val SearchViewModel.ids get() = state.value.results.map { it.summary.tmdbId }

    @Test
    fun typingWithinTheDebounceSearchesOnceForTheFinalText() = runTest(dispatcher) {
        val vm = viewModel { _, _ -> page(1, more = false) }
        listOf("d", "du", "dun", "dune").forEach {
            vm.onQuery(it)
            advanceTimeBy(100)
        }
        assertTrue(asked.isEmpty())
        assertTrue(vm.state.value.loading)

        advanceUntilIdle()
        assertEquals(listOf("dune" to 1), asked)
        assertEquals("dune", vm.state.value.query)
        assertEquals(listOf(1), vm.ids)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun aBlankQueryClearsAndSearchesNothing() = runTest(dispatcher) {
        val vm = viewModel { _, _ -> page(1) }
        vm.onQuery("   ")
        advanceUntilIdle()
        assertTrue(asked.isEmpty())

        vm.onQuery("a")
        advanceUntilIdle()
        vm.onQuery("")
        assertEquals(SearchState(), vm.state.value)
        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("a" to 1), asked)
    }

    @Test
    fun aBlankQueryDropsAPendingSearch() = runTest(dispatcher) {
        val vm = viewModel { _, _ -> page(1) }
        vm.onQuery("a")
        advanceTimeBy(100)
        vm.onQuery("")
        advanceUntilIdle()
        assertTrue(asked.isEmpty())
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun anOlderSearchCannotOverwriteANewerOne() = runTest(dispatcher) {
        val old = CompletableDeferred<Unit>()
        val vm = viewModel { query, _ ->
            // Deaf to cancellation, so the old result does arrive, late.
            if (query == "old") withContext(NonCancellable) { old.await() }
            page(if (query == "old") 1 else 2, more = query == "old")
        }
        vm.onQuery("old")
        advanceUntilIdle()
        vm.onQuery("new")
        advanceUntilIdle()
        old.complete(Unit)
        advanceUntilIdle()

        assertEquals("new", vm.state.value.query)
        assertEquals(listOf(2), vm.ids)
        assertTrue(vm.state.value.atEnd)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun aCancelledSearchLeavesTheNewerOneLoading() = runTest(dispatcher) {
        val never = CompletableDeferred<Unit>()
        val vm = viewModel { _, _ ->
            never.await()
            page(1)
        }
        vm.onQuery("old")
        advanceUntilIdle()
        vm.onQuery("new")
        runCurrent()
        assertTrue(vm.state.value.loading)
        assertFalse(vm.state.value.failed)
    }

    @Test
    fun theSameTextAgainDoesNotSearchAgain() = runTest(dispatcher) {
        val vm = viewModel { _, _ -> page(1) }
        vm.onQuery("a")
        advanceUntilIdle()
        vm.onQuery("a")
        vm.onQuery("a ")
        advanceUntilIdle()
        assertEquals(listOf("a" to 1), asked)
        assertEquals("a ", vm.state.value.query)
        assertEquals(listOf(1), vm.ids)
    }

    @Test
    fun loadMoreAppendsDedupsAndStopsAtTheEnd() = runTest(dispatcher) {
        val vm = viewModel { _, number ->
            if (number == 1) page(1, 2) else page(2, 3, more = false)
        }
        vm.onQuery("a")
        advanceUntilIdle()

        vm.loadMore()
        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf(1, 2, 3), vm.ids)
        assertTrue(vm.state.value.atEnd)

        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("a" to 1, "a" to 2), asked)
    }

    @Test
    fun aPageWithNothingPlayableGoesOnToTheNext() = runTest(dispatcher) {
        val vm = viewModel { _, number -> if (number < 3) page() else page(7) }
        vm.onQuery("a")
        advanceUntilIdle()
        assertEquals(listOf("a" to 1, "a" to 2, "a" to 3), asked)
        assertEquals(listOf(7), vm.ids)
    }

    @Test
    fun givesUpAfterManyPagesWithNothingPlayable() = runTest(dispatcher) {
        val vm = viewModel { _, _ -> page() }
        vm.onQuery("a")
        advanceUntilIdle()
        assertEquals(10, asked.size)
        assertTrue(vm.state.value.atEnd)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun aThrownSearchFailsAndRetryRunsItAgain() = runTest(dispatcher) {
        var broken = true
        val vm = viewModel { _, _ ->
            if (broken) throw IOException("offline")
            page(1)
        }
        vm.onQuery("a")
        advanceUntilIdle()
        assertTrue(vm.state.value.failed)
        assertFalse(vm.state.value.loading)

        vm.loadMore()
        advanceUntilIdle()
        assertEquals(1, asked.size)

        broken = false
        vm.retry()
        advanceUntilIdle()
        assertFalse(vm.state.value.failed)
        assertEquals(listOf(1), vm.ids)
        assertEquals(listOf("a" to 1, "a" to 1), asked)
    }

    @Test
    fun cancellationIsNotAFailure() = runTest(dispatcher) {
        val vm = viewModel { _, _ -> throw CancellationException("gone") }
        vm.onQuery("a")
        advanceUntilIdle()
        assertFalse(vm.state.value.failed)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun aSecretPhraseFlipsTheGateInsteadOfSearching() = runTest(dispatcher) {
        val vm = viewModel { _, _ -> page(1, more = false) }
        val notices = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.notices.toList(notices)
        }
        vm.onQuery("title")
        advanceUntilIdle()

        vm.onQuery(" I Love  Boobies ")
        advanceUntilIdle()

        assertTrue(AdultGate.unlocked.value)
        assertEquals(SearchState(), vm.state.value)
        assertEquals(listOf("title" to 1), asked)
        assertEquals(listOf(GATE_CONFIRMATION), notices)

        vm.onQuery("i hate boobies")
        advanceUntilIdle()

        assertFalse(AdultGate.unlocked.value)
        assertEquals(listOf("title" to 1), asked)
        assertEquals(listOf(GATE_CONFIRMATION, GATE_CONFIRMATION), notices)
    }

    @Test
    fun aSecretPhraseCallsOffTheSearchStillWaiting() = runTest(dispatcher) {
        val vm = viewModel { _, _ -> page(1, more = false) }
        vm.onQuery("i love boobie")
        vm.onQuery("i love boobies")
        advanceUntilIdle()

        assertTrue(asked.isEmpty())
        assertEquals(SearchState(), vm.state.value)
    }
}
