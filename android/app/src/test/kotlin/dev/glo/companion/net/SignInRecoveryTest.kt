package dev.glo.companion.net

import dev.glo.companion.data.LoginIssue
import dev.glo.companion.data.RouterRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SignInRecoveryTest {
    private val router = HiLinkMock().apply {
        answer("/api/monitoring/status", "<response><SignalIcon>4</SignalIcon><CurrentNetworkTypeEx>101</CurrentNetworkTypeEx></response>")
    }
    private val credentials = router.client().credentials
    private val repository = RouterRepository({ credentials }, { HiLinkClient(it, timeoutSeconds = 5) })

    @After fun tearDown() = router.close()

    @Test fun `a refusal is remembered between polls but reset gives one fresh try`() = runTest {
        router.answer("/api/user/authentication_login", "<error><code>108006</code></error>")
        val first = repository.snapshot().status
        assertFalse(first.authed)
        assertEquals(LoginIssue.WRONG_PASSWORD, first.loginIssue)
        assertEquals("108006", first.loginCode)
        repository.snapshot()
        assertEquals("polling must not retry a refused password", 1, router.count("/api/user/authentication_login"))

        // The user re-saves the same, correct password.
        router.answer("/api/user/authentication_login", "<response><serversignature>x</serversignature></response>")
        repository.reset()
        val after = repository.snapshot().status
        assertTrue(after.authed)
        assertEquals(null, after.loginIssue)
        assertEquals(2, router.count("/api/user/authentication_login"))
    }

    @Test fun `busy and locked are told apart`() = runTest {
        router.answer("/api/user/challenge_login", "<error><code>108005</code></error>")
        assertEquals(LoginIssue.BUSY, repository.snapshot().status.loginIssue)
        repository.reset()
        router.answer("/api/user/challenge_login", "<error><code>108007</code></error>")
        assertEquals(LoginIssue.LOCKED, repository.snapshot().status.loginIssue)
    }
}
