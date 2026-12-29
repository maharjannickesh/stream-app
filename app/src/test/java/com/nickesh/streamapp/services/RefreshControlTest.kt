package com.nickesh.streamapp.services

import com.nickesh.streamapp.ui.theme.Tokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshControlTest {
    @Test
    fun `the refresh icon shows only while search is fully collapsed`() {
        assertTrue(refreshIconVisible(searchActive = false, searchProgress = 0f))
        // Mid-collapse, and fully open.
        assertFalse(refreshIconVisible(searchActive = false, searchProgress = 0.4f))
        assertFalse(refreshIconVisible(searchActive = true, searchProgress = 1f))
        // The first frame of opening, before the crossfade has moved.
        assertFalse(refreshIconVisible(searchActive = true, searchProgress = 0f))
    }

    @Test
    fun `each refresh outcome has its own toast`() {
        assertEquals(RefreshToast("Updated", Tokens.Success), refreshToast(RefreshOutcome.UPDATED))
        assertEquals(
            RefreshToast("No changes", Tokens.TextSecondary),
            refreshToast(RefreshOutcome.NO_CHANGES),
        )
        assertEquals(
            RefreshToast("Couldn't refresh. Try again.", Tokens.Text),
            refreshToast(RefreshOutcome.FAILED),
        )
    }
}
