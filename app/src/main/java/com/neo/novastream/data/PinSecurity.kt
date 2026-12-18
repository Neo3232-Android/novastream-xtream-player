package com.neo.novastream.data

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PIN hashing and attempt limiting.
 *
 * New hashes: salted PBKDF2-HMAC-SHA256, stored as
 * "pbkdf2:v1:<iterations>:<saltB64>:<hashB64>".
 * Legacy hashes (unsalted SHA-256 hex of "domain:pin") still verify
 * so existing PINs keep working; callers upgrade them on first
 * successful verify via [needsUpgrade] + [hashPin].
 */
object PinSecurity {
    const val ITERATIONS = 120_000
    // Bounds (structural phase): a tampered stored hash must not
    // turn verify into a PBKDF2 denial-of-service, and PIN input
    // length is capped before hashing. Existing PINs (4-8 digits
    // in the UI) are unaffected.
    const val MAX_PIN_LENGTH = 64
    const val MIN_ITERATIONS = 10_000
    const val MAX_ITERATIONS = 2_000_000
    private const val MAX_SALT_BYTES = 64
    private const val MAX_HASH_BYTES = 64
    private const val SALT_BYTES = 16
    private const val KEY_BITS = 256
    private const val PREFIX = "pbkdf2:v1:"

    fun hashPin(pin: String): String {
        require(pin.isNotEmpty() && pin.length <= MAX_PIN_LENGTH) {
            "invalid PIN length"
        }
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val hash = derive(pin, salt, ITERATIONS)
        val enc = Base64.getEncoder()
        return PREFIX + ITERATIONS + ":" +
            enc.encodeToString(salt) + ":" + enc.encodeToString(hash)
    }

    fun needsUpgrade(stored: String): Boolean =
        stored.isNotBlank() && !stored.startsWith(PREFIX)

    /**
     * [legacyDomain] is the salt word the old scheme used
     * ("novastream" parental, "novastream-lock" app lock).
     */
    fun verify(pin: String, stored: String, legacyDomain: String): Boolean {
        if (stored.isBlank() || pin.isEmpty() ||
            pin.length > MAX_PIN_LENGTH
        ) {
            return false
        }
        if (!stored.startsWith(PREFIX)) {
            val legacy = sha256Hex("$legacyDomain:$pin")
            return MessageDigest.isEqual(
                legacy.toByteArray(Charsets.UTF_8),
                stored.lowercase().toByteArray(Charsets.UTF_8),
            )
        }
        val parts = stored.removePrefix(PREFIX).split(":")
        if (parts.size != 3) return false
        val iterations = parts[0].toIntOrNull() ?: return false
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) return false
        val dec = Base64.getDecoder()
        val salt = runCatching { dec.decode(parts[1]) }.getOrNull() ?: return false
        val expected = runCatching { dec.decode(parts[2]) }.getOrNull() ?: return false
        if (salt.isEmpty() || salt.size > MAX_SALT_BYTES ||
            expected.isEmpty() || expected.size > MAX_HASH_BYTES
        ) {
            return false
        }
        val actual = derive(pin, salt, iterations)
        return MessageDigest.isEqual(actual, expected)
    }

    fun confirmMatches(pin: String, confirm: String): Boolean =
        pin.isNotBlank() && pin.length <= MAX_PIN_LENGTH &&
            pin == confirm

    private fun derive(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_BITS)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
    }

    private fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** Persisted attempt-limit state for one PIN. */
    data class AttemptState(
        val failCount: Int = 0,
        val lockUntilMs: Long = 0L,
    ) {
        fun isLocked(nowMs: Long): Boolean = lockUntilMs > nowMs
        fun remainingMs(nowMs: Long): Long = (lockUntilMs - nowMs).coerceAtLeast(0L)
    }

    const val FREE_ATTEMPTS = 5

    /** Lockout grows with each failure past the free attempts. */
    fun lockoutMs(failCount: Int): Long = when {
        failCount < FREE_ATTEMPTS -> 0L
        failCount == FREE_ATTEMPTS -> 30_000L
        failCount == FREE_ATTEMPTS + 1 -> 2 * 60_000L
        failCount == FREE_ATTEMPTS + 2 -> 10 * 60_000L
        else -> 30 * 60_000L
    }

    fun onFailure(state: AttemptState, nowMs: Long): AttemptState {
        val count = (state.failCount + 1).coerceAtMost(1_000)
        val lock = lockoutMs(count)
        return AttemptState(
            failCount = count,
            lockUntilMs = if (lock > 0) nowMs + lock else state.lockUntilMs,
        )
    }

    fun onSuccess(): AttemptState = AttemptState()

    fun lockMessage(state: AttemptState, nowMs: Long): String {
        val remaining = state.remainingMs(nowMs)
        if (remaining <= 0) return ""
        val seconds = (remaining + 999) / 1000
        return if (seconds < 60) {
            "Too many wrong PINs. Try again in ${seconds}s."
        } else {
            "Too many wrong PINs. Try again in ${(seconds + 59) / 60} min."
        }
    }
}
