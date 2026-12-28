package com.coinfolio.portfolio.data.wallets.connect

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import org.bouncycastle.crypto.InvalidCipherTextException
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.KeyParameter
import org.json.JSONException
import org.json.JSONObject

/**
 * A topic of WalletConnect's relay, under which two sides that share [key] leave messages for each other: only they can
 * read or change them (ChaCha20 and Poly1305). The relay knows the topic by its [name], which does not tell the key.
 */
class SealedTopic(private val key: ByteArray) {
    val name: String = hex(MessageDigest.getInstance("SHA-256").digest(key))

    /** The key as the link to a wallet carries it. */
    fun key(): String = hex(key)

    /** [message] sealed with [start], which must be new for each message: 12 random bytes. */
    fun seal(message: String, start: ByteArray = fresh()): String {
        val sealed = worked(true, start, message.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(byteArrayOf(SHARED_KEY) + start + sealed)
    }

    /** What [message] says, as JSON; null when it is none, or cannot be opened. */
    fun read(message: String): JSONObject? = try {
        open(message)?.let { JSONObject(it) }
    } catch (_: JSONException) {
        null
    }

    /** What [message] says; null when it was sealed by someone else, changed on the way or is no such message. */
    fun open(message: String): String? = try {
        val bytes = Base64.getDecoder().decode(message)
        val body = START_BYTES + 1
        if (bytes.size > body && bytes[0] == SHARED_KEY) {
            String(worked(false, bytes.copyOfRange(1, body), bytes.copyOfRange(body, bytes.size)), Charsets.UTF_8)
        } else {
            null
        }
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: InvalidCipherTextException) {
        null
    }

    private fun worked(sealing: Boolean, start: ByteArray, text: ByteArray): ByteArray {
        val cipher = ChaCha20Poly1305().apply { init(sealing, AEADParameters(KeyParameter(key), TAG_BITS, start)) }
        val out = ByteArray(cipher.getOutputSize(text.size))
        val written = cipher.processBytes(text, 0, text.size, out, 0)
        cipher.doFinal(out, written)
        return out
    }

    private companion object {
        /** Before a message sealed with a key both sides have already. */
        const val SHARED_KEY: Byte = 0
        const val START_BYTES = 12
        const val TAG_BITS = 128

        fun fresh(): ByteArray = ByteArray(START_BYTES).also { SecureRandom().nextBytes(it) }
    }
}
