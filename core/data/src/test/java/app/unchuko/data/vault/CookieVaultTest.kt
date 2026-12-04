package app.unchuko.data.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class TestKeyProvider : KeyProvider {
    private val key: SecretKey by lazy {
        KeyGenerator.getInstance("AES").apply {
            init(256)
        }.generateKey()
    }

    override fun key(): SecretKey = key
}

class FailingKeyProvider(private val realKey: SecretKey) : KeyProvider {
    var callCount = 0
    
    override fun key(): SecretKey {
        callCount++
        if (callCount == 1) {
            throw java.security.KeyStoreException("Simulated transient Keystore failure")
        }
        return realKey
    }
}

class CookieVaultTest {
    @get:Rule
    val tmpFolder = TemporaryFolder()

    private lateinit var vaultDir: File
    private lateinit var tmpDir: File
    private lateinit var vault: CookieVault

    @Before
    fun setup() {
        vaultDir = tmpFolder.newFolder("vault")
        tmpDir = tmpFolder.newFolder("tmp")
        vault = CookieVault(vaultDir, TestKeyProvider())
    }

    @Test
    fun roundTrips() {
        val domain = "youtube.com"
        val cookies = """
            .youtube.com	TRUE	/	TRUE	1234567890	SESSIONID	abc123
            .youtube.com	TRUE	/	FALSE	1234567890	VISITOR_INFO	xyz789
        """.trimIndent()

        vault.put(domain, cookies)
        val retrieved = vault.get(domain)

        assertNotNull(retrieved)
        assertEquals(cookies, retrieved)
    }

    @Test
    fun ciphertextDoesNotContainPlaintext() {
        val domain = "youtube.com"
        val cookies = """
            .youtube.com	TRUE	/	TRUE	1234567890	SESSIONID	abc123
        """.trimIndent()

        vault.put(domain, cookies)

        // Read the raw file
        val files = vaultDir.listFiles()
        assertNotNull(files)
        assertEquals(1, files!!.size)

        val rawBytes = files[0].readBytes()
        val rawString = rawBytes.toString(Charsets.UTF_8)

        // Should not contain "SESSIONID" in plaintext
        assertFalse(rawString.contains("SESSIONID"))
    }

    @Test
    fun tempFileDeletedAfterBlock() {
        val domain = "youtube.com"
        val cookies = """
            .youtube.com	TRUE	/	TRUE	1234567890	SESSIONID	abc123
        """.trimIndent()

        vault.put(domain, cookies)

        var capturedFile: File? = null
        vault.withCookiesFile(setOf(domain), tmpDir) { file ->
            capturedFile = file
            assertTrue(file.exists())
            val content = file.readText()
            assertTrue(content.contains("# Netscape HTTP Cookie File"))
            assertTrue(content.contains("SESSIONID"))
        }

        // File should be deleted after block
        assertFalse(capturedFile!!.exists())
    }

    @Test
    fun tempFileDeletedWhenBlockThrows() {
        val domain = "youtube.com"
        val cookies = """
            .youtube.com	TRUE	/	TRUE	1234567890	SESSIONID	abc123
        """.trimIndent()

        vault.put(domain, cookies)

        var capturedFile: File? = null
        try {
            vault.withCookiesFile(setOf(domain), tmpDir) { file ->
                capturedFile = file
                assertTrue(file.exists())
                throw RuntimeException("Test exception")
            }
        } catch (e: RuntimeException) {
            // Expected
        }

        // File should still be deleted
        assertFalse(capturedFile!!.exists())
    }

    @Test
    fun removeDeletesDomain() {
        val domain = "youtube.com"
        val cookies = """
            .youtube.com	TRUE	/	TRUE	1234567890	SESSIONID	abc123
        """.trimIndent()

        vault.put(domain, cookies)
        assertNotNull(vault.get(domain))

        vault.remove(domain)
        assertNull(vault.get(domain))
        assertTrue(vault.domains().isEmpty())
    }

    @Test
    fun domainsReturnsStoredDomains() {
        vault.put("youtube.com", "cookie1")
        vault.put("instagram.com", "cookie2")
        vault.put("twitter.com", "cookie3")

        val domains = vault.domains()
        assertEquals(3, domains.size)
        assertTrue(domains.contains("youtube.com"))
        assertTrue(domains.contains("instagram.com"))
        assertTrue(domains.contains("twitter.com"))
    }

    @Test
    fun ivComesFromCipherAndIs12Bytes() {
        val domain = "youtube.com"
        val cookies = "cookie data"

        // Encrypt same content twice
        vault.put(domain, cookies)
        val files = vaultDir.listFiles()
        assertNotNull(files)
        val file1 = files!![0]
        val bytes1 = file1.readBytes()
        val iv1 = bytes1.copyOfRange(0, 12)
        
        // Decrypt first put
        val retrieved1 = vault.get(domain)
        assertNotNull(retrieved1)
        assertEquals(cookies, retrieved1)

        file1.delete()

        vault.put(domain, cookies)
        val files2 = vaultDir.listFiles()
        assertNotNull(files2)
        val file2 = files2!![0]
        val bytes2 = file2.readBytes()
        val iv2 = bytes2.copyOfRange(0, 12)

        // IVs should be 12 bytes
        assertEquals(12, iv1.size)
        assertEquals(12, iv2.size)

        // IVs should differ (randomized)
        assertFalse(iv1.contentEquals(iv2))

        // Second put should also decrypt successfully
        val retrieved2 = vault.get(domain)
        assertNotNull(retrieved2)
        assertEquals(cookies, retrieved2)
    }

    @Test
    fun tamperedFileReturnsNullAndIsRemoved() {
        val domain = "youtube.com"
        val cookies = "cookie data"

        vault.put(domain, cookies)

        // Find the file and tamper with it
        val files = vaultDir.listFiles()
        assertNotNull(files)
        val file = files!![0]
        assertTrue(file.exists())

        // Flip a byte in the ciphertext (not the IV)
        val bytes = file.readBytes()
        bytes[20] = (bytes[20].toInt() xor 0xFF).toByte()
        file.writeBytes(bytes)

        // get() should return null and delete the file
        val retrieved = vault.get(domain)
        assertNull(retrieved)
        assertFalse(file.exists())
    }

    @Test
    fun transientKeyFailureKeepsFile() {
        val domain = "youtube.com"
        val cookies = "cookie data"
        
        // Create a shared key
        val sharedKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val workingProvider = object : KeyProvider {
            override fun key(): SecretKey = sharedKey
        }
        val workingVault = CookieVault(vaultDir, workingProvider)
        
        val failingProvider = FailingKeyProvider(sharedKey)
        val failingVault = CookieVault(vaultDir, failingProvider)

        // Put with working provider
        workingVault.put(domain, cookies)
        
        // Verify file exists
        val files = vaultDir.listFiles()
        assertNotNull(files)
        assertEquals(1, files!!.size)
        val file = files[0]
        assertTrue(file.exists())

        // First get with failing provider should return null but keep file
        val result1 = failingVault.get(domain)
        assertNull(result1)
        assertTrue(file.exists())
        assertEquals(1, failingProvider.callCount)

        // Second get with now-working provider should succeed
        val result2 = failingVault.get(domain)
        assertNotNull(result2)
        assertEquals(cookies, result2)
        assertEquals(2, failingProvider.callCount)
    }
}
