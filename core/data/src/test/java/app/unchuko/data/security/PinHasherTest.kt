package app.unchuko.data.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class PinHasherTest {
    @Test
    fun verifiesCorrectPin() {
        val stored = PinHasher.hash("482915".toCharArray())
        assertTrue(PinHasher.verify("482915".toCharArray(), stored))
    }

    @Test
    fun rejectsWrongPin() {
        val stored = PinHasher.hash("482915".toCharArray())
        assertFalse(PinHasher.verify("482916".toCharArray(), stored))
        assertFalse(PinHasher.verify("4829150".toCharArray(), stored))
        assertFalse(PinHasher.verify("482915".toCharArray(), "garbage"))
        assertFalse(PinHasher.verify("482915".toCharArray(), ""))
    }

    @Test
    fun hashHasIterationsAndSalt() {
        val stored = PinHasher.hash("12345678".toCharArray())
        assertTrue(stored, stored.startsWith("pbkdf2:310000:"))
        val parts = stored.split(":")
        assertEquals(4, parts.size)
        assertEquals(16, Base64.getDecoder().decode(parts[2]).size)
        assertEquals(32, Base64.getDecoder().decode(parts[3]).size)
    }

    @Test
    fun samePinDifferentSalt() {
        val a = PinHasher.hash("246810".toCharArray())
        val b = PinHasher.hash("246810".toCharArray())
        assertNotEquals(a, b)
        assertNotEquals(a.split(":")[2], b.split(":")[2])
        assertTrue(PinHasher.verify("246810".toCharArray(), a))
        assertTrue(PinHasher.verify("246810".toCharArray(), b))
    }
}
