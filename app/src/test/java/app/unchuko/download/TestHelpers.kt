package app.unchuko.download

import app.unchuko.data.entities.MediaKind
import app.unchuko.data.vault.KeyProvider
import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Test key provider using plain AES key (not Keystore).
 * For JVM tests only.
 */
class TestKeyProvider : KeyProvider {
    private val aesKey: SecretKey = KeyGenerator.getInstance("AES").apply {
        init(256)
    }.generateKey()

    override fun key(): SecretKey = aesKey
}

/**
 * Fake Publisher for testing.
 */
data class PublishCall(
    val file: File,
    val kind: MediaKind,
    val hidden: Boolean
)

class FakePublisher : Publisher {
    val publishCalls = mutableListOf<PublishCall>()
    var nextResult: String = "content://media/external/video/123"

    override suspend fun publish(file: File, kind: MediaKind, hidden: Boolean): String {
        publishCalls.add(PublishCall(file, kind, hidden))
        return nextResult
    }
}
