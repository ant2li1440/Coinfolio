package com.coinfolio.portfolio.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.coinfolio.portfolio.data.wallets.WalletBook
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The text of [store], kept encrypted with AES-GCM under [key]: whoever copies the app's files reads nothing of it.
 * A text kept before it was encrypted is read as it is and encrypted at once. On a phone whose key store does not
 * work the text is kept as before, in the app's own files: losing it would be worse.
 */
class SealedText(private val store: WalletBook.Store, private val key: () -> SecretKey) : WalletBook.Store {
    override fun read(): String? {
        val kept = store.read()
        if (kept == null || kept.startsWith(SEALED)) return kept?.let { open(it.substring(SEALED.length)) }
        write(kept)
        return kept
    }

    override fun write(text: String) = store.write(seal(text)?.let { SEALED + it } ?: text)

    private fun seal(text: String): String? = tried {
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key()) }
        Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(text.toByteArray(Charsets.UTF_8)))
    }

    /** What [sealed] was; null when its key is gone. */
    private fun open(sealed: String): String? = tried {
        val bytes = Base64.getDecoder().decode(sealed)
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, bytes, 0, IV))
        String(cipher.doFinal(bytes, IV, bytes.size - IV), Charsets.UTF_8)
    }

    /** What [work] gives: tried twice, as the phone's key store sometimes fails once; null when it fails again. */
    private fun tried(work: () -> String): String? {
        repeat(TRIES) { runCatching(work).onSuccess { return it } }
        return null
    }

    companion object {
        /** What a sealed text begins with; the texts kept before began with «{». */
        private const val SEALED = "sealed1:"
        private const val CIPHER = "AES/GCM/NoPadding"
        private const val TRIES = 2
        private const val IV = 12
        private const val TAG_BITS = 128
        private const val KEY_BITS = 256
        private const val KEYSTORE = "AndroidKeyStore"

        /** The key named [alias], made when first asked for; it never leaves the phone's key store. */
        fun phoneKey(alias: String): SecretKey {
            val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            (store.getKey(alias, null) as? SecretKey)?.let { return it }
            val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            val spec = KeyGenParameterSpec.Builder(alias, purposes)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS).build()
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
            return generator.apply { init(spec) }.generateKey()
        }
    }
}
