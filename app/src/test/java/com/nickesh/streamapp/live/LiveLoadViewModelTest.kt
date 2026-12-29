package com.nickesh.streamapp.live

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
    fun tearDown() = Dispatchers.resetMain()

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
}
