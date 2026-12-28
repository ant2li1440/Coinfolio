package com.coinfolio.portfolio.data.wallets

import java.util.Locale

/**
 * The segwit addresses of Bitcoin (bc1…) and Litecoin (ltc1…): Bech32 for witness version 0 (BIP-173), Bech32m for
 * versions 1 to 16, taproot among them (BIP-350). The checksum catches any four mistyped characters.
 */
internal class Bech32 private constructor() {
    /** A witness program: what a segwit address pays to. */
    class Witness(val version: Int, val program: ByteArray)

    companion object {
        private const val CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
        private const val SEPARATOR = '1'
        private const val CHECKSUM = 6
        private const val BECH32_SUM = 1
        private const val BECH32M_SUM = 0x2bc830a3
        private const val TOP_SHIFT = 25
        private const val LOW_25 = 0x1ffffff
        private const val GROUP = 5
        private const val GROUP_MASK = 0x1f
        private const val BYTE_BITS = 8
        private const val BYTE_MASK = 0xff
        private const val HIGH_SHIFT = 5
        private const val MAX_VERSION = 16
        private const val MIN_PROGRAM = 2
        private const val MAX_PROGRAM = 40
        private val V0_PROGRAMS = setOf(20, 32)
        private val GENERATOR = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)

        /**
         * The witness of segwit address [text] for [hrp] (Bitcoin's is «bc», Litecoin's «ltc»), in either letter case
         * but not both; null when its checksum, version or program is wrong.
         */
        fun witness(hrp: String, text: String): Witness? {
            val lower = text.lowercase(Locale.ROOT)
            val oneCase = text == lower || text == text.uppercase(Locale.ROOT)
            val words = words(hrp, lower)?.takeIf { oneCase } ?: return null
            val version = words.first()
            val constant = if (version == 0) BECH32_SUM else BECH32M_SUM
            val program = regrouped(words.drop(1))?.takeIf { version <= MAX_VERSION && fits(version, it) }
            return program?.takeIf { polymod(hrp, words) == constant }?.let { Witness(version, it) }
        }

        /** The bytes of Bech32 text [text] after [hrp], in lower case; null when it is not that or is mistyped. */
        fun bytes(hrp: String, text: String): ByteArray? {
            val words = words(hrp, text) ?: return null
            return regrouped(words).takeIf { polymod(hrp, words) == BECH32_SUM }
        }

        /** [bytes] in Bech32 after [hrp]. */
        fun encode(hrp: String, bytes: ByteArray): String = written(hrp, words(bytes), BECH32_SUM)

        /** The segwit address of [hrp] that pays to [program] of witness [version]. */
        fun segwit(hrp: String, version: Int, program: ByteArray): String =
            written(hrp, listOf(version) + words(program), if (version == 0) BECH32_SUM else BECH32M_SUM)

        /** [bytes] regrouped into words of 5 bits, the last filled with zeros. */
        private fun words(bytes: ByteArray): List<Int> {
            val bits = bytes.flatMap { byte -> (BYTE_BITS - 1 downTo 0).map { byte.toInt() shr it and 1 } }
            return bits.chunked(GROUP) { group ->
                (0 until GROUP).fold(0) { word, place -> word * 2 + (group.getOrNull(place) ?: 0) }
            }
        }

        /** [words] after [hrp], with the checksum that ends in [constant]. */
        private fun written(hrp: String, words: List<Int>, constant: Int): String {
            val sum = polymod(hrp, words + List(CHECKSUM) { 0 }) xor constant
            val check = (CHECKSUM - 1 downTo 0).map { sum shr GROUP * it and GROUP_MASK }
            return hrp + SEPARATOR + (words + check).map { CHARSET[it] }.joinToString("")
        }

        /** The 5-bit words of [lower] between [hrp]'s separator and the checksum, the checksum kept at the end. */
        private fun words(hrp: String, lower: String): List<Int>? {
            val head = hrp + SEPARATOR
            val data = lower.takeIf { it.startsWith(head) }?.substring(head.length)
            val words = data?.map { CHARSET.indexOf(it) }
            return words?.takeIf { it.size > CHECKSUM && it.none { word -> word < 0 } }
        }

        /** Whether a witness [version] may pay to [program]: 2 to 40 bytes, and 20 or 32 for version 0. */
        private fun fits(version: Int, program: ByteArray): Boolean =
            program.size in MIN_PROGRAM..MAX_PROGRAM && (version != 0 || program.size in V0_PROGRAMS)

        /**
         * [words] without the checksum, as bytes: 5 bits each regrouped into 8, the last at most 4 bits of zeros
         * dropped; null when more are left over or they are not zeros.
         */
        private fun regrouped(words: List<Int>): ByteArray? {
            var bits = 0
            var count = 0
            val bytes = ArrayList<Byte>()
            for (word in words.dropLast(CHECKSUM)) {
                bits = bits shl GROUP or word
                count += GROUP
                if (count >= BYTE_BITS) {
                    count -= BYTE_BITS
                    bytes += (bits shr count and BYTE_MASK).toByte()
                }
            }
            val clean = count < GROUP && bits and ((1 shl count) - 1) == 0
            return if (clean) bytes.toByteArray() else null
        }

        /** The checksum remainder of [hrp] and [words]: 1 for Bech32, [BECH32M_SUM] for Bech32m. */
        private fun polymod(hrp: String, words: List<Int>): Int {
            val expanded = hrp.map { it.code shr HIGH_SHIFT } + 0 + hrp.map { it.code and GROUP_MASK } + words
            return expanded.fold(1) { check, word ->
                val top = check ushr TOP_SHIFT
                GENERATOR.indices.fold((check and LOW_25) shl GROUP xor word) { next, bit ->
                    if (top shr bit and 1 == 1) next xor GENERATOR[bit] else next
                }
            }
        }
    }
}
