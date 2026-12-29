package com.nickesh.streamapp.refresh

import com.nickesh.streamapp.ui.theme.Tokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RefreshDonePillTest {
    @Test
    fun `done is a green pill`() {
        assertEquals(DonePill("Library updated", Tokens.Success), donePillFor(ManualOutcome.Done))
    }

    @Test
    fun `failure is a red pill`() {
        assertEquals(
            DonePill("Couldn't update — still using your saved library", Tokens.Danger),
            donePillFor(ManualOutcome.Failed),
        )
    }

    @Test
    fun `starting shows no pill`() {
        assertNull(donePillFor(ManualOutcome.Started))
    }
}
