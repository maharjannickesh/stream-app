package com.nickesh.streamapp.live

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelPreviewTest {
    @Test
    fun `a focused card with a stream source previews`() =
        assertTrue(shouldPreview(focused = true, enabled = true))

    @Test
    fun `without focus or without a source nothing plays`() {
        assertFalse(shouldPreview(focused = false, enabled = true))
        assertFalse(shouldPreview(focused = true, enabled = false))
    }
}
