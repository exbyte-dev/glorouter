package dev.glo.companion.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalHistoryTest {
    @Test fun `old samples fall off the front`() {
        var history = SignalHistory(windowMs = 1_200)
        history = history.plus(SignalSample(0, -90, -60))
        history = history.plus(SignalSample(500, -91, -61))
        history = history.plus(SignalSample(1_600, -92, -62))
        assertEquals(listOf(500L, 1_600L), history.samples.map { it.atMs })
    }

    @Test fun `rsrp presence is tracked`() {
        val open = SignalHistory().plus(SignalSample(0, null, -60))
        assertFalse(open.hasRsrp)
        assertTrue(open.plus(SignalSample(1, -90, -60)).hasRsrp)
    }
}
