package com.nickesh.streamapp.data

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdultGateTest {
    // One gate for the whole test JVM: leave it as a fresh process would find it.
    @After
    fun tearDown() = AdultGate.hide()

    @Test
    fun hiddenUntilRevealedAndHiddenAgainOnRequest() {
        assertFalse(AdultGate.unlocked.value)
        AdultGate.reveal()
        assertTrue(AdultGate.unlocked.value)
        AdultGate.hide()
        assertFalse(AdultGate.unlocked.value)
    }
}
