package com.coinfolio.portfolio.data.wallets.connect

import java.security.MessageDigest
import java.security.SecureRandom
import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.engines.Salsa20Engine
import org.bouncycastle.crypto.engines.XSalsa20Engine
import org.bouncycastle.crypto.macs.Poly1305
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.params.ParametersWithIV
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
import org.bouncycastle.util.Pack

/**
 * The keys of one connection to a wallet: made for it, and thrown away with it. They only hide what the wallet answers
 * from whoever carries the answer; they have nothing to do with the keys of any coin.
 */
class ConnectionKeys(private val secret: ByteArray) {
    /** The half that is told to the wallet. */
    val public: ByteArray = X25519PrivateKeyParameters(secret).generatePublicKey().encoded

    /** The half that stays on the phone, to be kept while the wallet's app is open over this one. */
    fun secret(): ByteArray = secret.clone()

    /** What both sides work out of one's secret half and the other's [theirs]; an error when [theirs] is no key. */
    fun shared(theirs: ByteArray): ByteArray {
        val shared = ByteArray(X25519PublicKeyParameters.KEY_SIZE)
        X25519Agreement().run {
            init(X25519PrivateKeyParameters(secret))
            calculateAgreement(X25519PublicKeyParameters(theirs), shared, 0)
        }
        return shared
    }

    /** One more secret of this connection, for [purpose]: who learns it learns neither the keys nor another one. */
    fun derived(purpose: String): ByteArray = hmac(secret, purpose.toByteArray(Charsets.UTF_8))

    companion object {
        /** New keys nobody has had. */
        fun fresh(): ConnectionKeys = ConnectionKeys(
            ByteArray(X25519PrivateKeyParameters.KEY_SIZE).also { SecureRandom().nextBytes(it) },
        )
    }
}

/**
 * Messages between the owner of [mine] and the owner of [theirs] that nobody else can read or change, as NaCl's «box»
 * makes them (X25519, XSalsa20 and Poly1305): what Phantom's links and TON Connect's bridge carry.
 */
class NaclBox(mine: ConnectionKeys, theirs: ByteArray) {
    private val key = mixed(mine.shared(theirs))

    /** [message] sealed with [nonce], which must be new for each message: 24 random bytes. */
    fun seal(message: ByteArray, nonce: ByteArray): ByteArray {
        val (stream, tagKey) = opened(nonce)
        val body = ByteArray(message.size).also { stream.processBytes(message, 0, message.size, it, 0) }
        return tag(tagKey, body) + body
    }

    /** What [sealed] says, sealed with [nonce]; null when it was sealed by someone else or changed on the way. */
    fun open(sealed: ByteArray, nonce: ByteArray): ByteArray? {
        if (sealed.size < TAG_BYTES || nonce.size != NONCE_BYTES) return null
        val (stream, tagKey) = opened(nonce)
        val body = sealed.copyOfRange(TAG_BYTES, sealed.size)
        val untouched = MessageDigest.isEqual(tag(tagKey, body), sealed.copyOf(TAG_BYTES))
        return if (untouched) ByteArray(body.size).also { stream.processBytes(body, 0, body.size, it, 0) } else null
    }

    /** The cipher that starts at [nonce], past its first 32 bytes, and those bytes: the key of the message's tag. */
    private fun opened(nonce: ByteArray): Pair<XSalsa20Engine, ByteArray> {
        val stream = XSalsa20Engine().apply { init(true, ParametersWithIV(KeyParameter(key), nonce)) }
        val first = ByteArray(KEY_BYTES).also { stream.processBytes(it, 0, it.size, it, 0) }
        return stream to first
    }

    private fun tag(key: ByteArray, body: ByteArray): ByteArray {
        val mac = Poly1305().apply { init(KeyParameter(key)) }
        mac.update(body, 0, body.size)
        return ByteArray(TAG_BYTES).also { mac.doFinal(it, 0) }
    }

    companion object {
        const val NONCE_BYTES = 24
        private const val TAG_BYTES = 16
        private const val KEY_BYTES = 32

        /** A nonce for one message. */
        fun nonce(): ByteArray = ByteArray(NONCE_BYTES).also { SecureRandom().nextBytes(it) }

        private const val ROUNDS = 20
        private const val WORDS = 16

        /** «expand 32-byte k»: the constant words of the cipher, at its places 0, 5, 10 and 15. */
        private val SIGMA = mapOf(0 to 0x61707865, 5 to 0x3320646e, 10 to 0x79622d32, 15 to 0x6b206574)
        private val KEY_PLACES = listOf(1, 2, 3, 4, 11, 12, 13, 14)
        private val MIXED_PLACES = listOf(0, 5, 10, 15, 6, 7, 8, 9)

        /** The key of the box out of the [shared] secret: HSalsa20 of it and of sixteen zero bytes. */
        private fun mixed(shared: ByteArray): ByteArray {
            val words = Pack.littleEndianToInt(shared, 0, KEY_PLACES.size)
            val state = IntArray(WORDS)
            SIGMA.forEach { (place, word) -> state[place] = word }
            KEY_PLACES.forEachIndexed { index, place -> state[place] = words[index] }
            val mixed = IntArray(WORDS).also { Salsa20Engine.salsaCore(ROUNDS, state, it) }
            // The core adds the state once more at its end, which HSalsa20 does not: it is taken off again.
            return Pack.intToLittleEndian(MIXED_PLACES.map { mixed[it] - state[it] }.toIntArray())
        }
    }
}
