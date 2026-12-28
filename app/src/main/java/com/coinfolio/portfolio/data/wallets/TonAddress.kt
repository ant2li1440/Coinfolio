package com.coinfolio.portfolio.data.wallets

import java.util.Base64
import java.util.Locale

/**
 * An address on TON: a workchain (0, or −1 for the masterchain) and 32 bytes. People and wallets write it in Base64
 * with a checksum («UQ…», or «EQ…» for one that sends back what it cannot take: the same address), nodes as the
 * workchain and hex («0:…»). [test] is whether it was written for the test network.
 */
internal class TonAddress private constructor(
    private val workchain: Byte,
    private val hash: ByteArray,
    val test: Boolean = false,
) {
    /** The address as nodes write it, in upper case. */
    val raw: String get() = "$workchain:" + hash.joinToString("") { "%02X".format(it) }

    /** The address as wallets show it: «UQ…». */
    val friendly: String get() {
        val body = byteArrayOf(PLAIN, workchain) + hash
        val sum = checksum(body)
        val text = body + (sum shr BYTE_BITS).toByte() + sum.toByte()
        return Base64.getUrlEncoder().encodeToString(text)
    }

    companion object {
        /** The first byte of an address written for people: sends money back or not, and the test network's mark. */
        private const val BOUNCING: Byte = 0x11
        private const val PLAIN: Byte = 0x51
        private const val TEST = 0x80
        private const val KEY = 32
        private const val HEAD = 2
        private const val HEX = 16
        private const val BYTE_BITS = 8
        private const val BYTE = 0xff
        private const val CRC = 0x1021
        private const val CRC_TOP = 0x8000
        private const val CRC_BITS = 0xffff
        private val WRITTEN = Regex("[EUk0][Qf][A-Za-z0-9_+/-]{46}")
        private val RAW = Regex("(0|-1):(\\p{XDigit}{64})")

        /** Whether [text] is written as an address on TON, rightly or not. */
        fun looks(text: String): Boolean = WRITTEN.matches(text) || RAW.matches(text)

        /** The address written as [text]; null when it is none or its checksum does not match. */
        fun parse(text: String): TonAddress? {
            val raw = RAW.matchEntire(text)
            return when {
                raw != null -> {
                    val hash = raw.groupValues[2].lowercase(Locale.ROOT).chunked(2) { it.toString().toInt(HEX).toByte() }
                    TonAddress(raw.groupValues[1].toByte(), hash.toByteArray())
                }
                WRITTEN.matches(text) -> written(text)
                else -> null
            }
        }

        private fun written(text: String): TonAddress? {
            val bytes = Base64.getUrlDecoder().decode(text.replace('+', '-').replace('/', '_'))
            val body = bytes.copyOf(HEAD + KEY)
            val sum = (bytes[HEAD + KEY].toInt() and BYTE shl BYTE_BITS) or (bytes.last().toInt() and BYTE)
            val flags = body.first().toInt() and BYTE
            val known = (flags and TEST.inv()).toByte() in listOf(BOUNCING, PLAIN)
            return TonAddress(body[1], body.copyOfRange(HEAD, body.size), flags and TEST != 0)
                .takeIf { known && sum == checksum(body) }
        }

        /** The checksum of [bytes]: CRC-16 of the XMODEM kind. */
        private fun checksum(bytes: ByteArray): Int = bytes.fold(0) { crc, byte ->
            (0 until BYTE_BITS).fold(crc xor (byte.toInt() and BYTE shl BYTE_BITS)) { value, _ ->
                (if (value and CRC_TOP != 0) (value shl 1) xor CRC else value shl 1) and CRC_BITS
            }
        }
    }
}
