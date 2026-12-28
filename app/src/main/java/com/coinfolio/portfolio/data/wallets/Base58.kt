package com.coinfolio.portfolio.data.wallets

import java.math.BigInteger

/**
 * Base58, the alphabet of Bitcoin's older addresses and keys, of the networks that took them over, and of Solana's
 * addresses: digits and letters without 0, O, I and l, so that none can be mistaken for another. The XRP Ledger writes
 * the same characters in an order of its own ([RIPPLE]). Base58Check adds the first four bytes of a double SHA-256 of
 * the payload, so that a mistyped character is caught.
 */
internal class Base58 private constructor() {
    companion object {
        /** Bitcoin's order of the characters. */
        const val BITCOIN = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"

        /** The XRP Ledger's order of them. */
        const val RIPPLE = "rpshnaf39wBUDNEGHJKLM4PQRST7VWXYZ2bcdeCg65jkm8oFqi1tuvAxyz"
        private const val CHECK = 4
        private val BASE = BigInteger.valueOf(BITCOIN.length.toLong())

        /**
         * The bytes [text] stands for in [alphabet], each leading first character of it («1» in Bitcoin's) a zero byte;
         * null when a character is not Base58.
         */
        fun decode(text: String, alphabet: String = BITCOIN): ByteArray? {
            if (text.any { it !in alphabet }) return null
            val number = text.fold(BigInteger.ZERO) { sum, char ->
                sum * BASE + BigInteger.valueOf(alphabet.indexOf(char).toLong())
            }
            val zeros = ByteArray(text.takeWhile { it == alphabet[0] }.length)
            val digits = number.toByteArray().dropWhile { it == 0.toByte() }.toByteArray()
            return zeros + digits
        }

        /** [bytes] in Base58, each leading zero byte a «1». */
        fun encode(bytes: ByteArray): String {
            val digits = StringBuilder()
            var number = BigInteger(1, bytes)
            while (number.signum() > 0) {
                val (rest, digit) = number.divideAndRemainder(BASE)
                digits.append(BITCOIN[digit.toInt()])
                number = rest
            }
            repeat(bytes.takeWhile { it == 0.toByte() }.size) { digits.append(BITCOIN[0]) }
            return digits.reverse().toString()
        }

        /** [payload] in Base58Check. */
        fun encodeChecked(payload: ByteArray): String =
            encode(payload + Hashes.sha256(Hashes.sha256(payload)).copyOf(CHECK))

        /** The payload of Base58Check [text] in [alphabet]; null when it is not Base58 or its checksum is wrong. */
        fun decodeChecked(text: String, alphabet: String = BITCOIN): ByteArray? {
            val bytes = decode(text, alphabet)?.takeIf { it.size > CHECK } ?: return null
            val payload = bytes.copyOf(bytes.size - CHECK)
            val sum = Hashes.sha256(Hashes.sha256(payload))
            return payload.takeIf { (0 until CHECK).all { bytes[payload.size + it] == sum[it] } }
        }
    }
}
