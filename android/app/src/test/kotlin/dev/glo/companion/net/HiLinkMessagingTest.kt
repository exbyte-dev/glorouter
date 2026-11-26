package dev.glo.companion.net

import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HiLinkMessagingTest {
    private val router = HiLinkMock()
    private val fast = PollTiming(1, 3)
    @After fun tearDown() = router.close()

    @Test fun `inbox rows decode with unread from Smstat`() = runTest {
        router.answer(
            "/api/sms/sms-list",
            "<response><Messages><Message><Smstat>0</Smstat><Index>40001</Index><Phone>Glo</Phone>" +
                "<Content>Fish &amp;amp; chips</Content><Date>2026-11-26 09:41:10</Date></Message></Messages></response>",
            "<response><Messages></Messages></response>",
        )
        val inbox = router.client().smsList()
        assertEquals(listOf(SmsMessage("40001", "Glo", "Fish & chips", "2026-11-26 09:41", unread = true, outgoing = false)), inbox)
        val list = router.bodies("/api/sms/sms-list").first()
        assertTrue(list.contains("<BoxType>1</BoxType>"))
        assertTrue(list.contains("<PageIndex>1</PageIndex>"))
    }

    @Test fun `send uses the nested phone shape`() = runTest {
        router.answer("/api/sms/send-sms", "<response>OK</response>")
        router.client().smsSend("08051234567", "Hi <there>")
        val body = router.bodies("/api/sms/send-sms").single()
        assertTrue(body.contains("<Index>-1</Index>"))
        assertTrue(body.contains("<Phones><Phone>08051234567</Phone></Phones>"))
        assertTrue(body.contains("<Content>Hi &lt;there&gt;</Content>"))
        assertTrue(body.contains("<Length>10</Length>"))
    }

    @Test fun `delete and mark read go one index at a time and refuse junk`() = runTest {
        router.answer("/api/sms/delete-sms", "<response>OK</response>")
        router.answer("/api/sms/set-read", "<response>OK</response>")
        val client = router.client()
        assertEquals(2, client.smsDelete(listOf("40001", "40002")))
        assertEquals(listOf("40001", "40002"), router.bodies("/api/sms/delete-sms").map { Regex("<Index>(\\d+)").find(it)!!.groupValues[1] })
        client.smsMarkRead(listOf("40003"))
        assertEquals(1, router.count("/api/sms/set-read"))
        try { client.smsDelete(listOf("1;2")); throw AssertionError() } catch (e: SmsFailed) {}
    }

    @Test fun `ussd polls through in-progress to the reply`() = runTest {
        router.answer("/api/ussd/send", "<response>OK</response>")
        router.answer("/api/ussd/get", "<error><code>111019</code></error>", "<response><content>Balance N5</content></response>")
        val result = router.client().ussdSend("*310#", fast)
        assertEquals(UssdResult("Balance N5", UssdState.COMPLETE), result)
        assertTrue(router.bodies("/api/ussd/send").single().contains("<content>*310#</content><codeType>CodeTypeRequest</codeType>"))
    }

    @Test fun `ussd menus prompt, errors and timeouts are reported`() = runTest {
        router.answer("/api/ussd/send", "<response>OK</response>")
        router.answer("/api/ussd/get", "<response><content>Menu\n1. A\n2. B</content></response>")
        assertEquals(UssdState.PROMPT, router.client().ussdSend("*1#", fast).state)
        router.answer("/api/ussd/get", "<error><code>111018</code></error>")
        assertEquals(UssdState.ERROR, router.client().ussdSend("*1#", fast).state)
        router.answer("/api/ussd/get", "<error><code>111019</code></error>")
        assertEquals(UssdState.TIMEOUT, router.client().ussdSend("*1#", fast).state)
    }
}
