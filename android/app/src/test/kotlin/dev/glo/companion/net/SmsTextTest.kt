package dev.glo.companion.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsTextTest {
    @Test fun `part counts follow the encoding`() {
        assertEquals(0 to 160, SmsText.smsParts(""))
        assertEquals(1 to 160, SmsText.smsParts("a".repeat(160)))
        assertEquals(2 to 153, SmsText.smsParts("a".repeat(161)))
        assertEquals(1 to 70, SmsText.smsParts("☕".repeat(70)))
        assertEquals(2 to 67, SmsText.smsParts("☕".repeat(71)))
    }

    @Test fun `gsm7 check`() {
        assertTrue(SmsText.isGsm7("Hello {}€ café"))
        assertFalse(SmsText.isGsm7("你好"))
    }
}
