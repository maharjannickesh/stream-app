package com.nickesh.streamapp.services

import androidx.compose.ui.unit.dp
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
    fun `search alone stays centred, and only a pair makes room for refresh`() {
        assertEquals(0.dp, searchShift(hasRefresh = false, searchProgress = 0f))
        assertEquals((-32).dp, searchShift(hasRefresh = true, searchProgress = 0f))
        // The pair slides back to the middle as search opens.
        assertEquals(0.dp, searchShift(hasRefresh = true, searchProgress = 1f))
    }

    @Test
    fun `each refresh outcome has its own toast`() {
        assertEquals(RefreshToast("Updated", Tokens.Success), refreshToast(RefreshOutcome.UPDATED))
        assertEquals(
            RefreshToast("Couldn't refresh. Try again.", Tokens.Text),
            refreshToast(RefreshOutcome.FAILED),
        )
    }
}
