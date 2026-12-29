package com.nickesh.streamapp.live

import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.data.ContentSection
import com.nickesh.streamapp.data.Region
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
        assertEquals(LiveLoad.Failed(), vm.state.value)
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
}
