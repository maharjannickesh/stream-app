package com.nickesh.streamapp.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class LivePageTest {
    @Test
    fun `a page's view model is kept until the channels are invalidated`() {
        assertEquals(freshKey("live-section-News", 2), freshKey("live-section-News", 2))
        assertNotEquals(freshKey("live-section-News", 2), freshKey("live-section-News", 3))
    }
}
