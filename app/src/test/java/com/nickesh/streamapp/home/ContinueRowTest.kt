package com.nickesh.streamapp.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContinueRowTest {
    @Test
    fun aCardNotYetStartedHasNoProgressBar() {
        assertFalse(showsProgressBar(0f))
    }

    @Test
    fun aPartWatchedCardHasAProgressBar() {
        assertTrue(showsProgressBar(0.4f))
    }
}
