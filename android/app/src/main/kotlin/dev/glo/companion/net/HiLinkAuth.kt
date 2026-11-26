package dev.glo.companion.net

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The B311's SCRAM-SHA256 client proof, ported from `GloClient.login` in
 * glorouter/client.py and docs/protocol.md.
 *
 * The trap, as the protocol notes put it: Huawei's JavaScript calls
 * `CryptoJS.HmacSHA256(message, key)` with the arguments swapped relative to
 * RFC 5802. So "Client Key" is the HMAC *key* and the salted password is the
 * *message*, and likewise the auth message is the key for the signature.
 * HiLinkAuthTest pins this against a vector generated from the Python.
 */
internal object HiLinkAuth {

    private val random = SecureRandom()

    /** 16 random bytes as lowercase hex, like `secrets.token_hex(16)`. */
    fun firstNonce(): String = ByteArray(16).also(random::nextBytes).toHex()

    fun clientProof(
        password: String,
        saltHex: String,
        iterations: Int,
        firstNonce: String,
        serverNonce: String,
    ): String {
        val salt = saltHex.hexToBytes() ?: throw LoginFailed("The router sent a malformed login salt.")
        val authMessage = "$firstNonce,$serverNonce,$serverNonce"
        val saltedPassword = pbkdf2Sha256(password.toByteArray(Charsets.UTF_8), salt, iterations)
        val clientKey = hmac(key = "Client Key".toByteArray(), message = saltedPassword)
        val storedKey = MessageDigest.getInstance("SHA-256").digest(clientKey)
        val signature = hmac(key = authMessage.toByteArray(), message = storedKey)
        return ByteArray(clientKey.size) { (clientKey[it].toInt() xor signature[it].toInt()).toByte() }.toHex()
    }

    /**
     * PBKDF2-HMAC-SHA256 for one 32-byte block, written out rather than taken
     * from SecretKeyFactory: providers disagree on how a password's chars
     * become bytes, and Python encodes UTF-8. A mismatch would burn a login
     * attempt on the device.
     */
    fun pbkdf2Sha256(password: ByteArray, salt: ByteArray, iterations: Int): ByteArray {
        require(iterations > 0) { "iterations must be positive" }
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(password, "HmacSHA256")) }
        var u = mac.doFinal(salt + byteArrayOf(0, 0, 0, 1))
        val out = u.copyOf()
        repeat(iterations - 1) {
            u = mac.doFinal(u)
            for (i in out.indices) out[i] = (out[i].toInt() xor u[i].toInt()).toByte()
        }
        return out
    }

    private fun hmac(key: ByteArray, message: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            doFinal(message)
        }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun String.hexToBytes(): ByteArray? {
        if (length % 2 != 0) return null
        return ByteArray(length / 2) { i ->
            val hi = Character.digit(this[i * 2], 16)
            val lo = Character.digit(this[i * 2 + 1], 16)
            if (hi < 0 || lo < 0) return null
            ((hi shl 4) or lo).toByte()
        }
    }
}
