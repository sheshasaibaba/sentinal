package com.androidblocker.serious.core.data.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Salted PBKDF2-HmacSHA256 hashing for the master password and unlock pattern.
 * Stored format: `p1$<iterations>$<saltB64>$<hashB64>`.
 *
 * Values without the `p1$` prefix are treated as legacy plain-text (pre-hardening installs) so
 * existing users are not locked out; [needsRehash] lets the caller upgrade them in place.
 */
object SecretHasher {
    private const val PREFIX = "p1$"
    private const val ITERATIONS = 60_000
    private const val SALT_BYTES = 16
    private const val KEY_BITS = 256
    private const val ALGORITHM = "PBKDF2WithHmacSHA256"

    private val secureRandom = SecureRandom()

    fun hash(secret: String): String {
        val salt = ByteArray(SALT_BYTES).also(secureRandom::nextBytes)
        val derived = derive(secret, salt, ITERATIONS)
        val b64 = Base64.getEncoder()
        return "$PREFIX$ITERATIONS$${b64.encodeToString(salt)}$${b64.encodeToString(derived)}"
    }

    fun isHashed(stored: String): Boolean = stored.startsWith(PREFIX)

    fun needsRehash(stored: String): Boolean = stored.isNotEmpty() && !isHashed(stored)

    fun verify(candidate: String, stored: String): Boolean {
        if (stored.isEmpty()) return false
        if (!isHashed(stored)) {
            // Legacy plain-text value: constant-time comparison.
            return MessageDigest.isEqual(candidate.toByteArray(), stored.toByteArray())
        }
        val parts = stored.removePrefix(PREFIX).split('$')
        if (parts.size != 3) return false
        val iterations = parts[0].toIntOrNull() ?: return false
        val decoder = Base64.getDecoder()
        val salt = runCatching { decoder.decode(parts[1]) }.getOrNull() ?: return false
        val expected = runCatching { decoder.decode(parts[2]) }.getOrNull() ?: return false
        val actual = derive(candidate, salt, iterations)
        return MessageDigest.isEqual(actual, expected)
    }

    fun patternToSecret(pattern: List<Int>): String = pattern.joinToString("-")

    private fun derive(secret: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(secret.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
