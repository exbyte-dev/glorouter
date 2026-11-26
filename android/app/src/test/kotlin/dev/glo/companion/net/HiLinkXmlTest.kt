package dev.glo.companion.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HiLinkXmlTest {
    @Test fun `parses a flat response`() {
        val r = HiLinkXml.parse("<?xml version=\"1.0\"?><response><SignalIcon>4</SignalIcon><x/></response>")!!
        assertEquals("response", r.name)
        assertEquals("4", r["SignalIcon"])
        assertEquals("", r["x"])
        assertEquals("", r["missing"])
    }

    @Test fun `parses errors and bare OK`() {
        assertEquals("108006", HiLinkXml.parse("<error><code>108006</code><message></message></error>")!!["code"])
        assertEquals("OK", HiLinkXml.parse("<response>OK</response>")!!.text)
    }

    @Test fun `parses a message list`() {
        val r = HiLinkXml.parse("<response><Messages><Message><Index>1</Index></Message><Message><Index>2</Index></Message></Messages></response>")!!
        assertEquals(listOf("1", "2"), r.child("Messages")!!.all("Message").map { it["Index"] })
    }

    @Test fun `non-xml is null and doctypes are refused`() {
        assertNull(HiLinkXml.parse("{\"json\":1}"))
        assertNull(HiLinkXml.parse("<!DOCTYPE x [<!ENTITY e \"boom\">]><response>&e;</response>"))
    }

    @Test fun `requests escape values but not raw fragments`() {
        val xml = HiLinkXml.request("Content" to "a<b & c", "Phones" to RawXml("<Phone>1</Phone>"))
        assertTrue(xml.contains("<Content>a&lt;b &amp; c</Content>"))
        assertTrue(xml.contains("<Phones><Phone>1</Phone></Phones>"))
    }

    @Test fun `text helpers`() {
        assertEquals("a<b>&\"'é", HiLinkText.unescape("a&lt;b&gt;&amp;&quot;&#39;&#xe9;"))
        assertEquals("2026-11-26 09:41", HiLinkText.shortDate("2026-11-26 09:41:10"))
        assertEquals("whenever", HiLinkText.shortDate("whenever"))
        assertTrue(HiLinkText.looksLikeMenu("Menu\n1. Balance\n2. Data"))
        assertTrue(!HiLinkText.looksLikeMenu("Your balance is N1,250.00"))
    }
}
