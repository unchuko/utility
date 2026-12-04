package app.unchuko.data.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * App-lock PIN hashing: PBKDF2-HMAC-SHA256, 310,000 iterations, 16-byte salt, 256-bit key.
 * Stored as `pbkdf2:310000:<saltB64>:<hashB64>`.
 *
 * Deliberately slow (~hundreds of ms on a phone): call from Dispatchers.Default, never Main.
 * The caller's PIN array is not cleared here (callers own it); the internal key spec's copy is.
 */
object PinHasher {
    const val ITERATIONS = 310_000
    const val MIN_LENGTH = 6
    const val MAX_LENGTH = 12
    private const val SALT_BYTES = 16
    private const val KEY_BITS = 256
    private const val PREFIX = "pbkdf2"

    private val random = SecureRandom()

    fun isValidPin(pin: CharArray): Boolean = pin.size in MIN_LENGTH..MAX_LENGTH && pin.all { it in '0'..'9' }

    fun hash(pin: CharArray): String {
        require(isValidPin(pin)) { "PIN must be $MIN_LENGTH–$MAX_LENGTH digits" }
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val key = derive(pin, salt, ITERATIONS)
        val b64 = Base64.getEncoder()
        return "$PREFIX:$ITERATIONS:${b64.encodeToString(salt)}:${b64.encodeToString(key)}".also { key.fill(0) }
    }

    fun verify(pin: CharArray, stored: String): Boolean {
        val parts = stored.split(":")
        if (parts.size != 4 || parts[0] != PREFIX) return false
        // Never accept a weaker stored work factor than ours (nor an absurd one that would hang the check).
        val iterations = parts[1].toIntOrNull()?.takeIf { it in ITERATIONS..ITERATIONS * 4 } ?: return false
        val (salt, expected) = try {
            Base64.getDecoder().decode(parts[2]) to Base64.getDecoder().decode(parts[3])
        } catch (_: IllegalArgumentException) {
            return false
        }
        if (salt.size != SALT_BYTES || expected.size != KEY_BITS / 8) return false
        if (pin.isEmpty()) return false
        val actual = derive(pin, salt, iterations)
        return MessageDigest.isEqual(actual, expected).also { actual.fill(0) }
    }

    private fun derive(pin: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin, salt, iterations, KEY_BITS)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
