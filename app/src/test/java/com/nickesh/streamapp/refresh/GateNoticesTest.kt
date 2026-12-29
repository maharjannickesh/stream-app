package com.nickesh.streamapp.refresh

import com.nickesh.streamapp.data.GATE_CONFIRMATION
import com.nickesh.streamapp.services.RefreshToast
import com.nickesh.streamapp.ui.theme.Tokens
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class GateNoticesTest {
    @Test
    fun `every change is confirmed but not where the gate started`() = runTest {
        val confirmation = RefreshToast(GATE_CONFIRMATION, Tokens.Text)

        assertEquals(
            listOf(confirmation, confirmation),
            gateNotices(flowOf(false, true, false)).toList(),
        )
    }
}
