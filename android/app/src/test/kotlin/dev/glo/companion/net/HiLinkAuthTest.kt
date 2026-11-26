package dev.glo.companion.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HiLinkAuthTest {
    /**
     * Generated from glorouter/client.py's login arithmetic with the salt and
     * nonces from docs/protocol.md and the password "hunter2". If this fails,
     * the app would be sending proofs the router rejects — and every rejection
     * counts toward the account lockout.
     */
    @Test fun `client proof matches the Python`() {
        assertEquals(
            "ba1922344764ae8a0b6b49405b84c2e55b1c7d47daed8a608827aa96e411ce4d",
            HiLinkAuth.clientProof(
                password = "hunter2",
                saltHex = "dc3bd028c18a7ba26ad3086bc4bb0c7e3406a8141f32d57044a3f7234f1ccd9e",
                iterations = 1000,
                firstNonce = "3a4f89b2c17e0d44e59128f0a3c7b6e1",
                serverNonce = "3fa2c97bbdf2908fd95221fcd67d9812NkczZpTNouzlbR5Lmc7kshKhrNta8VHN",
            ),
        )
    }

    /** RFC 6070-style check of the hand-written PBKDF2 against a known SHA-256 vector. */
    @Test fun `pbkdf2 matches a published vector`() {
        val out = HiLinkAuth.pbkdf2Sha256("password".toByteArray(), "salt".toByteArray(), 2)
        assertEquals("ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43",
            out.joinToString("") { "%02x".format(it) })
    }

    @Test fun `first nonce is 32 hex characters and random`() {
        val a = HiLinkAuth.firstNonce()
        assertTrue(a.matches(Regex("[0-9a-f]{32}")))
        assertTrue(a != HiLinkAuth.firstNonce())
    }
}
