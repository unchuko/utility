package app.unchuko.data.vault

import javax.crypto.SecretKey

interface KeyProvider {
    fun key(): SecretKey
}
