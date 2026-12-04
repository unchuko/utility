package app.unchuko.data.vault

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class AndroidKeystoreKeyProvider(
    private val alias: String = "unchuko_cookie_key"
) : KeyProvider {

    @Volatile
    private var cachedKey: SecretKey? = null

    @Synchronized
    override fun key(): SecretKey {
        // Return cached key if available
        cachedKey?.let { return it }

        val keyStore = KeyStore.getInstance("AndroidKeyStore")
        keyStore.load(null)

        // Try to get existing key
        val existingKey = keyStore.getKey(alias, null) as? SecretKey
        if (existingKey != null) {
            cachedKey = existingKey
            return existingKey
        }

        // Generate new key
        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )

        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(false)
            .build()

        keyGenerator.init(spec)
        val newKey = keyGenerator.generateKey()
        cachedKey = newKey
        return newKey
    }
}
