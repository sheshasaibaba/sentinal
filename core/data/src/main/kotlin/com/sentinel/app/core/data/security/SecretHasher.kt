package com.sentinel.app.core.data.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Salted PBKDF2-HmacSHA256 hashing for the master password, unlock pattern, and recovery key.
 * Stored format: `p1$<iterations>$<saltB64>$<hashB64>`.
 *
 * Security rationale for 120,000 iterations:
 * - Balances offline brute-force resistance on mobile hardware with responsive off-main-thread
 *   verification (Dispatchers.Default) during Unlock Gauntlet authentication.
 * - Existing lower-iteration `p1$` hashes (e.g., 60,000 iterations from earlier releases) remain
 *   verifiable within `[MIN_ITERATIONS, MAX_ITERATIONS]`; [needsIterationUpgrade] detects them so
 *   callers can rehash safely when the plaintext secret is next verified.
 *
 * Values without the `p1$` prefix are treated as legacy plain-text (pre-hardening installs) so
 * existing users are not locked out; [needsRehash] lets the caller upgrade them in place.
 */
object SecretHasher {
    private const val PREFIX = "p1$"
    const val CURRENT_ITERATIONS = 120_000
    private const val ITERATIONS = CURRENT_ITERATIONS
    private const val MIN_ITERATIONS = 10_000
    private const val MAX_ITERATIONS = 1_000_000
    private const val SALT_BYTES = 16
    private const val KEY_BITS = 256
    private const val ALGORITHM = "PBKDF2WithHmacSHA256"

    private val secureRandom = SecureRandom()

    fun hash(secret: String): String = hashWithIterations(secret, ITERATIONS)

    internal fun hashWithIterations(secret: String, iterations: Int): String {
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) {
            "PBKDF2 iterations must be in $MIN_ITERATIONS..$MAX_ITERATIONS"
        }
        val salt = ByteArray(SALT_BYTES).also(secureRandom::nextBytes)
        val derived = derive(secret, salt, iterations)
        val b64 = Base64.getEncoder()
        return "$PREFIX$iterations$${b64.encodeToString(salt)}$${b64.encodeToString(derived)}"
    }

    fun isHashed(stored: String): Boolean = stored.startsWith(PREFIX)

    fun needsRehash(stored: String): Boolean = stored.isNotEmpty() && !isHashed(stored)

    fun parsedIterations(stored: String): Int? {
        if (!isHashed(stored)) return null
        val parts = stored.removePrefix(PREFIX).split('$')
        if (parts.size != 3) return null
        return parts[0].toIntOrNull()
    }

    fun needsIterationUpgrade(stored: String): Boolean {
        if (stored.isEmpty()) return false
        if (!isHashed(stored)) return true
        val iterations = parsedIterations(stored) ?: return false
        return iterations in MIN_ITERATIONS until CURRENT_ITERATIONS
    }

    fun verify(candidate: String, stored: String): Boolean {
        if (stored.isEmpty()) return false
        if (!isHashed(stored)) {
            // Legacy plain-text value: constant-time comparison.
            return MessageDigest.isEqual(candidate.toByteArray(), stored.toByteArray())
        }
        val parts = stored.removePrefix(PREFIX).split('$')
        if (parts.size != 3) return false
        val iterations = parts[0].toIntOrNull() ?: return false
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) return false
        val decoder = Base64.getDecoder()
        val salt = runCatching { decoder.decode(parts[1]) }.getOrNull() ?: return false
        val expected = runCatching { decoder.decode(parts[2]) }.getOrNull() ?: return false
        if (salt.isEmpty() || expected.isEmpty()) return false
        val actual = runCatching { derive(candidate, salt, iterations) }.getOrNull() ?: return false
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
