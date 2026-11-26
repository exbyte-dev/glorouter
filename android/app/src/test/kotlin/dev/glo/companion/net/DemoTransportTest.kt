package dev.glo.companion.net

import dev.glo.companion.data.RouterRepository
import dev.glo.companion.data.SignalMetric
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Demo mode has to drive the same code paths the real router does. */
class DemoTransportTest {
    private val client = HiLinkClient(DemoTransport.CREDENTIALS, baseClient = DemoTransport.okHttpClient())
    private val repository = RouterRepository({ DemoTransport.CREDENTIALS }, { client })

    @Test fun `snapshot is signed in with rsrp, mode, data and traffic`() = runTest {
        val s = repository.snapshot()
        assertTrue(s.status.authed)
        assertEquals(SignalMetric.RSRP, s.status.reading!!.metric)
        assertEquals(-88, s.status.rsrpDbm)
        assertEquals(NetworkMode.AUTO, s.mode!!.configured)
        assertEquals(true, s.dataEnabled)
        assertTrue(s.status.traffic!!.monthDown!! > 0)
    }

    @Test fun `mode and data writes take effect`() = runTest {
        assertEquals(NetworkMode.LTE_ONLY, repository.setMode(NetworkMode.LTE_ONLY).configured)
        assertEquals(false, repository.setDataEnabled(false))
        val s = repository.snapshot()
        assertEquals(NetworkMode.LTE_ONLY, s.mode!!.configured)
        assertEquals(false, s.dataEnabled)
    }

    @Test fun `messages and ussd work end to end`() = runTest {
        val fast = PollTiming(1, 3)
        assertTrue(client.smsList().any { it.unread })
        client.smsSend("123", "Hello")
        assertTrue(client.smsList().any { it.outgoing && it.text == "Hello" })
        val unread = client.smsList().filter { it.unread }.map { it.id }
        client.smsMarkRead(unread)
        assertTrue(client.smsList().none { it.unread })
        assertEquals(UssdState.PROMPT, client.ussdSend("*123#", fast).state)
        assertEquals(UssdState.COMPLETE, client.ussdSend("1", fast).state)
    }
}
