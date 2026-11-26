package dev.glo.companion.net

import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class HiLinkClientTest {
    private val router = HiLinkMock()

    @After fun tearDown() = router.close()

    private suspend inline fun <reified T : Throwable> expect(crossinline block: suspend () -> Unit): T {
        try { block() } catch (e: Throwable) { if (e is T) return e; throw e }
        fail("expected ${T::class.simpleName}"); error("unreachable")
    }

    @Test fun `login runs the SCRAM handshake with the session cookie and tokens`() = runTest {
        val client = router.client()
        client.ensureAuth()
        assertTrue(client.isAuthenticated)
        val challenge = router.requests.first { it.path == "/api/user/challenge_login" }
        assertEquals("SessionID=sess1", challenge.getHeader("Cookie"))
        assertEquals("t1", challenge.getHeader("__RequestVerificationToken"))
        val body = challenge.body.readUtf8()
        assertTrue(body.contains("<username>admin</username>"))
        assertTrue(body.contains("<mode>1</mode>"))
        val nonce = Regex("<firstnonce>(\\w+)</firstnonce>").find(body)!!.groupValues[1]
        val auth = router.requests.first { it.path == "/api/user/authentication_login" }
        assertEquals("t2", auth.getHeader("__RequestVerificationToken"))
        val expected = HiLinkAuth.clientProof("pw", "00ff", 2, nonce, "srv")
        assertTrue(auth.body.readUtf8().contains("<clientproof>$expected</clientproof><finalnonce>srv</finalnonce>"))
    }

    @Test fun `each request spends a token and absorbs fresh ones`() = runTest {
        router.answer("/api/monitoring/status", "<response><SignalIcon>3</SignalIcon></response>")
        val client = router.client()
        repeat(6) { client.get("/api/monitoring/status") }
        val sent = router.requests.filter { it.path == "/api/monitoring/status" }.map { it.getHeader("__RequestVerificationToken") }
        assertEquals(sent.size, sent.toSet().size)
        // Three from SesTokInfo, then the ones handed back in headers: no refill needed.
        assertEquals(1, router.count("/api/webserver/SesTokInfo"))
    }

    @Test fun `a wrong password is refused and never retried`() = runTest {
        router.answer("/api/user/authentication_login", "<error><code>108006</code></error>")
        val client = router.client()
        expect<LoginFailed> { client.ensureAuth() }
        expect<LoginFailed> { client.ensureAuth() }
        expect<LoginFailed> { client.ensureAuth() }
        assertEquals(1, router.count("/api/user/authentication_login"))
    }

    @Test fun `another session backs off instead of hammering`() = runTest {
        router.answer("/api/user/challenge_login", "<error><code>108005</code></error>")
        var now = 0L
        val client = router.client(clock = { now })
        expect<RouterBusy> { client.ensureAuth() }
        expect<RouterBusy> { client.ensureAuth() }
        assertEquals(1, router.count("/api/user/challenge_login"))
        now += 31_000
        expect<RouterBusy> { client.ensureAuth() }
        assertEquals(2, router.count("/api/user/challenge_login"))
    }

    @Test fun `an expired session logs in again once and retries`() = runTest {
        router.answer("/api/net/net-mode", "<error><code>125002</code></error>", "<response><NetworkMode>03</NetworkMode></response>")
        val client = router.client()
        assertEquals("03", client.get("/api/net/net-mode")["NetworkMode"])
        assertEquals(1, router.count("/api/user/authentication_login"))
    }

    @Test fun `other errors surface with their code`() = runTest {
        router.answer("/api/net/net-mode", "<error><code>100005</code></error>")
        val e = expect<HiLinkError> { router.client().get("/api/net/net-mode") }
        assertEquals("100005", e.code)
    }

    @Test fun `no password means no login attempt`() = runTest {
        expect<LoginFailed> { router.client(password = "").ensureAuth() }
        assertEquals(0, router.count("/api/user/challenge_login"))
    }

    @Test fun `non-xml is reported as unreachable`() = runTest {
        router.answer("/api/monitoring/status", "not xml")
        expect<RouterUnreachable> { router.client().get("/api/monitoring/status") }
    }
}
