package com.coinfolio.portfolio.data.wallets

import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.digests.RIPEMD160Digest
import org.bouncycastle.crypto.ec.CustomNamedCurves
import org.bouncycastle.math.ec.ECPoint

/**
 * A public key with the code its children are worked out with (BIP-32). The children of a public one are public too:
 * they are enough to know an account's addresses, and never to spend from them.
 */
internal class ExtendedKey private constructor(private val point: ECPoint, private val code: ByteArray) {
    /** The key as addresses are made of it: 33 bytes. */
    val bytes: ByteArray get() = point.getEncoded(true)

    /** The child numbered [index], from 0; those of an account's private key alone are not to be had. */
    fun child(index: Int): ExtendedKey {
        require(index >= 0) { "No public child $index" }
        val mac = Mac.getInstance(HMAC).apply { init(SecretKeySpec(code, HMAC)) }
        val sum = mac.doFinal(bytes + ByteBuffer.allocate(Int.SIZE_BYTES).putInt(index).array())
        val step = BigInteger(1, sum.copyOf(HALF))
        val child = CURVE.g.multiply(step).add(point).normalize()
        // One number in 2^127 has no child: the standard skips it, and nobody has ever met it.
        check(step < CURVE.n && !child.isInfinity) { "no child $index" }
        return ExtendedKey(child, sum.copyOfRange(HALF, sum.size))
    }

    /** The x of the key that pays to this one alone through taproot (BIP-341, with no scripts): 32 bytes. */
    fun taproot(): ByteArray {
        val even = if (point.affineYCoord.testBitZero()) point.negate().normalize() else point
        val x = even.affineXCoord.encoded
        val tag = Hashes.sha256("TapTweak".toByteArray(Charsets.US_ASCII))
        val tweak = BigInteger(1, Hashes.sha256(tag + tag + x))
        return CURVE.g.multiply(tweak).add(even).normalize().affineXCoord.encoded
    }

    /** The address Ethereum and the networks like it give this key (EIP-55). */
    fun ethereum(): String {
        val hash = Keccak.hash(point.getEncoded(false).copyOfRange(1, POINT))
        return "0x" + WalletAddresses.checksummed(hash.takeLast(ADDRESS).joinToString("") { "%02x".format(it) })
    }

    companion object {
        private const val HMAC = "HmacSHA512"
        private const val HALF = 32

        /** The bytes of a key written whole, of an address of Ethereum's, and of what stands for an account's key. */
        private const val POINT = 65
        private const val ADDRESS = 20
        private const val WRITTEN = 78
        private const val KEY = 33
        private val CURVE = CustomNamedCurves.getByName("secp256k1")

        /** The key written as [text] in Base58Check («xpub…»), of whatever network; null when it is none. */
        fun read(text: String): ExtendedKey? {
            val payload = Base58.decodeChecked(text)?.takeIf { it.size == WRITTEN } ?: return null
            val key = WRITTEN - KEY
            return of(payload.copyOfRange(key, WRITTEN), payload.copyOfRange(key - HALF, key))
        }

        /** The key of [bytes] (33, as addresses use it) with the chain code [code]; null when it is no key. */
        fun of(bytes: ByteArray, code: ByteArray): ExtendedKey? = try {
            CURVE.curve.decodePoint(bytes).takeIf { !it.isInfinity }?.let { ExtendedKey(it, code) }
        } catch (ignored: IllegalArgumentException) {
            null
        }
    }
}

/** The hashes Bitcoin's addresses are made with. */
internal object Hashes {
    private const val RIPEMD = 20

    fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

    /** RIPEMD-160 of SHA-256 of [bytes]: 20 bytes. */
    fun hash160(bytes: ByteArray): ByteArray {
        val first = sha256(bytes)
        val digest = RIPEMD160Digest().apply { update(first, 0, first.size) }
        return ByteArray(RIPEMD).also { digest.doFinal(it, 0) }
    }
}
