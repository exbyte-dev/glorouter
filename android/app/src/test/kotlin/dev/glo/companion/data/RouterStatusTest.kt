package dev.glo.companion.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouterStatusTest {
    private val status = mapOf("SignalIcon" to "4", "CurrentNetworkTypeEx" to "101", "ConnectionStatus" to "901")

    @Test fun `bars are the reading until signed in`() {
        val s = RouterStatus.from(status, null, null, null, authed = false, note = "x")
        assertEquals(SignalMetric.BARS, s.reading!!.metric)
        assertEquals(SignalLevel.EXCELLENT, s.reading!!.level)
        assertEquals("LTE", s.networkType)
        assertEquals(ConnectionState.Connected, s.connection)
    }

    @Test fun `rsrp wins once device signal is readable, units stripped`() {
        val s = RouterStatus.from(status, mapOf("rsrp" to "-95dBm", "rssi" to "-67dBm", "rsrq" to "-11.0dB", "sinr" to "10dB", "band" to "3"),
            mapOf("FullName" to "glo"), null, authed = true, note = null)
        assertEquals(SignalMetric.RSRP, s.reading!!.metric)
        assertEquals(-95, s.rsrpDbm)
        assertEquals("-11.0", s.rsrq)
        assertEquals("10", s.snr)
        assertEquals("glo", s.operator)
    }

    @Test fun `no service means no reading`() {
        val s = RouterStatus.from(mapOf("SignalIcon" to "3", "CurrentNetworkTypeEx" to "0"), null, null, null, false, null)
        assertNull(s.reading)
    }

    @Test fun `mode state keeps the band masks`() {
        val m = NetModeState.from(mapOf("NetworkMode" to "0302", "NetworkBand" to "3FFF", "LTEBand" to "C5"))
        assertEquals(dev.glo.companion.net.NetworkMode.LTE_3G, m.configured)
        assertEquals("3FFF", m.networkBand)
    }
}
