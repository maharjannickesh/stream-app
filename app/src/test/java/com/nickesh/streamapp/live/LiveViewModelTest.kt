package com.nickesh.streamapp.live

import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.data.ContentSection
import com.nickesh.streamapp.data.NowPlaying
import com.nickesh.streamapp.data.Region
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private var loads = 0

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val channel = Channel(1, "Sky Sports", null, null, "7", "UK", false)

    private val home = LiveHome(
        listOf(ContentSection("Sports", listOf(channel))),
        listOf(Region("UK", "United Kingdom", 1, null)),
    )

    private fun viewModel(load: suspend () -> LiveHome = { home }) =
        LiveViewModel(load = { loads++; load() })

    @Test
    fun loadedHomeIsReady() = runTest(dispatcher) {
        val vm = viewModel()
        assertEquals(LiveLoad.Loading, vm.state.value)
        runCurrent()
        assertEquals(LiveLoad.Ready(home), vm.state.value)
    }

    @Test
    fun focusUpdatesAndClears() = runTest(dispatcher) {
        val vm = viewModel()
        assertNull(vm.focused.value)
        vm.onFocus(channel)
        assertEquals(channel, vm.focused.value)
        vm.onFocus(null)
        assertNull(vm.focused.value)
    }

    @Test
    fun throwingLoadIsFailedWithoutTheExceptionMessage() = runTest(dispatcher) {
        val vm = viewModel { error("http://provider.example/secret") }
        runCurrent()
        assertEquals(LiveLoad.Failed, vm.state.value)
    }

    @Test
    fun emptyHomeIsFailed() = runTest(dispatcher) {
        val vm = viewModel { LiveHome(emptyList(), emptyList()) }
        runCurrent()
        assertTrue(vm.state.value is LiveLoad.Failed)
    }

    @Test
    fun retryLoadsAgain() = runTest(dispatcher) {
        var fail = true
        val vm = viewModel { if (fail) error("offline") else home }
        runCurrent()
        fail = false
        vm.retry()
        assertEquals(LiveLoad.Loading, vm.state.value)
        runCurrent()
        assertEquals(2, loads)
        assertEquals(LiveLoad.Ready(home), vm.state.value)
    }

    private val guided = Channel(2, "BBC One", null, "bbc1.uk", "7", "UK", false)
    private val other = Channel(3, "ITV", null, "itv.uk", "7", "UK", false)
    private val unguided = Channel(4, "Kantipur", null, "  ", "9", "NEPAL", false)

    private val epgAsked = mutableListOf<Int>()
    private val backdropAsked = mutableListOf<String>()

    private fun programme(ch: Channel) = NowPlaying("Show ${ch.streamId}", "Later", 0, 3600)

    /** Like the repository, asks nothing of the guide for a channel that is not in it. */
    private fun enriching(
        guide: suspend (Channel) -> NowPlaying? = { ch ->
            if (ch.epgChannelId.isNullOrBlank()) null else programme(ch)
        },
        art: suspend (String) -> String? = { "http://img/$it" },
    ) = LiveViewModel(
        load = { home },
        nowPlayingOf = { epgAsked += it.streamId; guide(it) },
        backdropOf = { backdropAsked += it; art(it) },
    )

    @Test
    fun focusEnrichesAfterTheDebounceGuideThenBackdrop() = runTest(dispatcher) {
        val art = CompletableDeferred<String>()
        val vm = enriching(art = { art.await() })
        vm.onFocus(guided)
        advanceTimeBy(299)
        runCurrent()
        assertTrue(epgAsked.isEmpty())
        assertNull(vm.nowPlaying.value)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(programme(guided), vm.nowPlaying.value)
        assertNull(vm.heroBackdrop.value)

        art.complete("http://img/show")
        runCurrent()
        assertEquals("http://img/show", vm.heroBackdrop.value)
        assertEquals(listOf("Show 2"), backdropAsked)
    }

    @Test
    fun aChannelNotInTheGuideAsksForNoBackdrop() = runTest(dispatcher) {
        val vm = enriching()
        vm.onFocus(unguided)
        advanceUntilIdle()
        assertNull(vm.nowPlaying.value)
        assertNull(vm.heroBackdrop.value)
        assertEquals(0, backdropAsked.size)
    }

    @Test
    fun refocusClearsAtOnceAndOnlyTheLastFocusIsAsked() = runTest(dispatcher) {
        val vm = enriching()
        vm.onFocus(guided)
        advanceUntilIdle()
        vm.onFocus(other)
        assertNull(vm.nowPlaying.value)
        assertNull(vm.heroBackdrop.value)

        advanceTimeBy(100)
        vm.onFocus(guided)
        advanceTimeBy(100)
        vm.onFocus(other)
        advanceUntilIdle()
        assertEquals(listOf(2, 3), epgAsked)
        assertEquals(programme(other), vm.nowPlaying.value)
        assertEquals("http://img/Show 3", vm.heroBackdrop.value)
    }

    @Test
    fun aLateAnswerForAnOldFocusIsDropped() = runTest(dispatcher) {
        val late = CompletableDeferred<Unit>()
        val vm = enriching(guide = { ch ->
            // Deaf to cancellation, so the old result does arrive.
            if (ch == guided) withContext(NonCancellable) { late.await() }
            programme(ch)
        })
        vm.onFocus(guided)
        advanceUntilIdle()
        vm.onFocus(other)
        advanceUntilIdle()
        late.complete(Unit)
        advanceUntilIdle()
        assertEquals(programme(other), vm.nowPlaying.value)
        assertEquals("http://img/Show 3", vm.heroBackdrop.value)
        assertEquals(listOf("Show 3"), backdropAsked)
    }

    @Test
    fun losingFocusCancelsAndClears() = runTest(dispatcher) {
        val vm = enriching()
        vm.onFocus(guided)
        advanceTimeBy(100)
        vm.onFocus(null)
        advanceUntilIdle()
        assertTrue(epgAsked.isEmpty())
        assertNull(vm.nowPlaying.value)
    }

    @Test
    fun aThrownLookupLeavesNothing() = runTest(dispatcher) {
        val vm = enriching(art = { error("http://provider.example/secret") })
        vm.onFocus(guided)
        advanceUntilIdle()
        assertEquals(programme(guided), vm.nowPlaying.value)
        assertNull(vm.heroBackdrop.value)
    }

    @Test
    fun retryClearsFocusAndEnrichment() = runTest(dispatcher) {
        val vm = enriching()
        runCurrent()
        vm.onFocus(guided)
        advanceUntilIdle()
        vm.retry()
        assertNull(vm.focused.value)
        assertNull(vm.nowPlaying.value)
        assertNull(vm.heroBackdrop.value)
    }
}
