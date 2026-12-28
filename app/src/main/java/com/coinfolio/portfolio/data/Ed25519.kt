package com.coinfolio.portfolio.data

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer

/**
 * Ed25519 signatures (RFC 8032) by Bouncy Castle: for Coinbase's keys of that kind and for the relay of WalletConnect.
 * Android has none of its own on the versions the app runs on.
 */
internal object Ed25519 {
    /** The public key of the 32-byte private [seed]. */
    fun publicKey(seed: ByteArray): ByteArray = Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded

    /** The signature of [message] by the key with [seed]: 64 bytes. */
    fun sign(seed: ByteArray, message: ByteArray): ByteArray = Ed25519Signer().run {
        init(true, Ed25519PrivateKeyParameters(seed, 0))
        update(message, 0, message.size)
        generateSignature()
    }
}
