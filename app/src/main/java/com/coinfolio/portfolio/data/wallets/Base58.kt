package com.coinfolio.portfolio.data.wallets

import java.math.BigInteger
import java.security.MessageDigest

/**
 * Base58, the alphabet of Bitcoin's older addresses and keys and of Solana's addresses: digits and letters without
 * 0, O, I and l, so that none can be mistaken for another. Base58Check adds the first four bytes of a double SHA-256
 * of the payload, so that a mistyped character is caught.
 */
internal class Base58 private constructor() {
    companion object {
        private const val ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
        private const val CHECK = 4
        private val BASE = BigInteger.valueOf(ALPHABET.length.toLong())

        /** The bytes [text] stands for, each leading «1» a zero byte; null when a character is not Base58. */
        fun decode(text: String): ByteArray? {
            if (text.any { it !in ALPHABET }) return null
            val number = text.fold(BigInteger.ZERO) { sum, char ->
                sum * BASE + BigInteger.valueOf(ALPHABET.indexOf(char).toLong())
            }
            val zeros = ByteArray(text.takeWhile { it == ALPHABET[0] }.length)
            val digits = number.toByteArray().dropWhile { it == 0.toByte() }.toByteArray()
            return zeros + digits
        }

        /** [bytes] in Base58, each leading zero byte a «1». */
        fun encode(bytes: ByteArray): String {
            val digits = StringBuilder()
            var number = BigInteger(1, bytes)
            while (number.signum() > 0) {
                val (rest, digit) = number.divideAndRemainder(BASE)
                digits.append(ALPHABET[digit.toInt()])
                number = rest
            }
            repeat(bytes.takeWhile { it == 0.toByte() }.size) { digits.append(ALPHABET[0]) }
            return digits.reverse().toString()
        }

        /** The payload of Base58Check [text]; null when it is not Base58 or its checksum does not match. */
        fun decodeChecked(text: String): ByteArray? {
            val bytes = decode(text)?.takeIf { it.size > CHECK } ?: return null
            val payload = bytes.copyOf(bytes.size - CHECK)
            val sum = sha256(sha256(payload))
            return payload.takeIf { (0 until CHECK).all { bytes[payload.size + it] == sum[it] } }
        }

        private fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
    }
}
