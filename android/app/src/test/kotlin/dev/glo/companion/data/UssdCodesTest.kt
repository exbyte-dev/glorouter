package dev.glo.companion.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mirrors tests/test_ussd_store.py. */
class UssdCodesTest {
    @Test fun `round trips`() {
        val codes = listOf(UssdCode("Balance", "*310#"), UssdCode("Data \"plan\"", "*131#"))
        assertEquals(codes, UssdCodes.decode(UssdCodes.encode(codes)))
    }

    @Test fun `garbage reads as empty`() {
        assertTrue(UssdCodes.decode(null).isEmpty())
        assertTrue(UssdCodes.decode("not json").isEmpty())
        assertTrue(UssdCodes.decode("{\"label\":\"x\"}").isEmpty())
        assertEquals(listOf(UssdCode("a", "1")), UssdCodes.decode("[{\"label\":\"a\",\"code\":\"1\"},{\"label\":\"b\"}]"))
    }

    @Test fun `saving an existing label replaces it, ignoring case`() {
        val start = listOf(UssdCode("Balance", "*310#"))
        assertEquals(listOf(UssdCode("BALANCE", "*311#")), UssdCodes.save(start, " BALANCE ", " *311# "))
        assertEquals(2, UssdCodes.save(start, "Data", "*131#").size)
    }

    @Test fun `remove ignores case`() {
        val start = listOf(UssdCode("Balance", "*310#"), UssdCode("Data", "*131#"))
        assertEquals(listOf(UssdCode("Data", "*131#")), UssdCodes.remove(start, "balance"))
    }
}
