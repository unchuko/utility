package app.unchuko.data.vault

import android.security.keystore.KeyPermanentlyInvalidatedException
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.ProviderException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

class CookieVault(
    private val dir: File,
    private val keys: KeyProvider
) {
    init {
        if (!dir.exists()) {
            dir.mkdirs()
        }
    }

    fun put(domain: String, netscapeLines: String) {
        val file = fileForDomain(domain)
        val key = keys.key()

        // Encrypt: domain on first line, then netscape content
        val plaintext = "$domain\n$netscapeLines"
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")

        // Let Keystore generate the IV (randomized encryption required)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        require(iv.size == 12) { "Expected 12-byte IV from Keystore, got ${iv.size}" }

        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

        // Write: IV (12 bytes) + ciphertext (includes 128-bit tag)
        file.writeBytes(iv + ciphertext)
    }

    fun get(domain: String): String? {
        val file = fileForDomain(domain)
        if (!file.exists()) return null

        try {
            val data = file.readBytes()
            // Minimum size: 12-byte IV + 16-byte GCM tag
            if (data.size < 28) {
                file.delete()
                return null
            }

            val iv = data.copyOfRange(0, 12)
            val ciphertext = data.copyOfRange(12, data.size)

            val key = keys.key()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            val plaintext = cipher.doFinal(ciphertext).toString(Charsets.UTF_8)

            // First line is domain, rest is netscape content
            val lines = plaintext.lines()
            if (lines.isEmpty()) {
                // Malformed: no domain line
                file.delete()
                return null
            }
            return lines.drop(1).joinToString("\n")
        } catch (e: AEADBadTagException) {
            // Tampered or wrong key - delete
            file.delete()
            return null
        } catch (e: KeyPermanentlyInvalidatedException) {
            // Key permanently invalid - delete
            file.delete()
            return null
        } catch (e: GeneralSecurityException) {
            // Transient security error - keep file
            return null
        } catch (e: ProviderException) {
            // Transient provider error - keep file
            return null
        } catch (e: IOException) {
            // I/O error - keep file
            return null
        }
    }

    fun remove(domain: String) {
        val file = fileForDomain(domain)
        file.delete()
    }

    fun domains(): Set<String> {
        return dir.listFiles()
            ?.filter { it.extension == "bin" }
            ?.mapNotNull { file ->
                try {
                    val data = file.readBytes()
                    if (data.size < 28) return@mapNotNull null

                    val iv = data.copyOfRange(0, 12)
                    val ciphertext = data.copyOfRange(12, data.size)

                    val key = keys.key()
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                    val plaintext = cipher.doFinal(ciphertext).toString(Charsets.UTF_8)

                    // First line is the domain
                    plaintext.lines().firstOrNull()
                } catch (e: AEADBadTagException) {
                    // Skip tampered files
                    null
                } catch (e: KeyPermanentlyInvalidatedException) {
                    // Skip if key is invalid
                    null
                } catch (e: GeneralSecurityException) {
                    // Skip on transient security error
                    null
                } catch (e: ProviderException) {
                    // Skip on transient provider error
                    null
                } catch (e: IOException) {
                    // Skip on I/O error
                    null
                }
            }
            ?.toSet()
            ?: emptySet()
    }

    // inline so callers can run suspending work (e.g. a yt-dlp download) inside the block.
    inline fun <T> withCookiesFile(domains: Set<String>, tmpDir: File, block: (File) -> T): T {
        if (!tmpDir.exists()) {
            tmpDir.mkdirs()
        }

        // Use createTempFile for safer file creation
        val cookieFile = File.createTempFile("cookies-", ".txt", tmpDir)

        try {
            // Set permissions: remove all, then add owner-only
            val r1 = cookieFile.setReadable(false, false)
            val w1 = cookieFile.setWritable(false, false)
            val r2 = cookieFile.setReadable(true, true)
            val w2 = cookieFile.setWritable(true, true)

            if (!r1 || !w1 || !r2 || !w2) {
                cookieFile.delete()
                throw SecurityException("Failed to set owner-only permissions on temp file")
            }

            // Collect all cookie data
            val allLines = mutableListOf<String>()
            allLines.add("# Netscape HTTP Cookie File")
            domains.forEach { domain ->
                get(domain)?.let { lines ->
                    allLines.add(lines)
                }
            }

            // Write after permissions are set
            cookieFile.writeText(allLines.joinToString("\n"))

            return block(cookieFile)
        } finally {
            if (cookieFile.exists()) {
                cookieFile.delete()
            }
        }
    }

    private fun fileForDomain(domain: String): File {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(domain.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(dir, "$hash.bin")
    }
}
