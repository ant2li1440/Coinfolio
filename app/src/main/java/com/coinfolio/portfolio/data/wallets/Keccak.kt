package com.coinfolio.portfolio.data.wallets

/**
 * Keccak-256 as Ethereum uses it: the original Keccak padding, not SHA3-256's. Here only for the checksum that the
 * letter case of an Ethereum address carries (EIP-55).
 */
internal class Keccak private constructor() {
    companion object {
        /** Bytes taken in per permutation: 1600 bits of state less twice the 256 of the digest. */
        private const val RATE = 136
        private const val DIGEST = 32
        private const val ROUNDS = 24
        private const val SIDE = 5
        private const val LANES = SIDE * SIDE
        private const val LANE_BYTES = 8
        private const val BYTE_BITS = 8
        private const val BYTE_MASK = 0xFFL
        private const val FIRST_PAD = 0x01
        private const val LAST_PAD = 0x80

        /** The round constants of Keccak-f[1600], one a round. */
        private val ROUND_CONSTANTS = longArrayOf(
            0x0000000000000001uL.toLong(), 0x0000000000008082uL.toLong(), 0x800000000000808AuL.toLong(),
            0x8000000080008000uL.toLong(), 0x000000000000808BuL.toLong(), 0x0000000080000001uL.toLong(),
            0x8000000080008081uL.toLong(), 0x8000000000008009uL.toLong(), 0x000000000000008AuL.toLong(),
            0x0000000000000088uL.toLong(), 0x0000000080008009uL.toLong(), 0x000000008000000AuL.toLong(),
            0x000000008000808BuL.toLong(), 0x800000000000008BuL.toLong(), 0x8000000000008089uL.toLong(),
            0x8000000000008003uL.toLong(), 0x8000000000008002uL.toLong(), 0x8000000000000080uL.toLong(),
            0x000000000000800AuL.toLong(), 0x800000008000000AuL.toLong(), 0x8000000080008081uL.toLong(),
            0x8000000000008080uL.toLong(), 0x0000000080000001uL.toLong(), 0x8000000080008008uL.toLong(),
        )

        /** How far each lane turns in the ρ step, by lane x + 5y. */
        private val ROTATIONS = intArrayOf(
            0, 1, 62, 28, 27,
            36, 44, 6, 55, 20,
            3, 10, 43, 25, 39,
            41, 45, 15, 21, 8,
            18, 2, 61, 56, 14,
        )

        /** Where each lane x + 5y goes in the π step: to lane y + 5(2x + 3y). */
        private val PLACES = IntArray(LANES) { lane ->
            val x = lane % SIDE
            val y = lane / SIDE
            y + SIDE * ((2 * x + 3 * y) % SIDE)
        }

        /** The 32-byte Keccak-256 digest of [input]. */
        fun hash(input: ByteArray): ByteArray {
            val padded = padded(input)
            val state = LongArray(LANES)
            for (block in 0 until padded.size / RATE) {
                for (lane in 0 until RATE / LANE_BYTES) {
                    state[lane] = state[lane] xor lane(padded, block * RATE + lane * LANE_BYTES)
                }
                permute(state)
            }
            return ByteArray(DIGEST) { (state[it / LANE_BYTES] ushr (it % LANE_BYTES * BYTE_BITS)).toByte() }
        }

        /** [input] padded to whole blocks: a 1 bit after it, then zeros, then a 1 bit at the end of the block. */
        private fun padded(input: ByteArray): ByteArray {
            val padded = input.copyOf((input.size / RATE + 1) * RATE)
            padded[input.size] = (padded[input.size].toInt() or FIRST_PAD).toByte()
            padded[padded.size - 1] = (padded[padded.size - 1].toInt() or LAST_PAD).toByte()
            return padded
        }

        /** The little-endian lane of [bytes] starting [at]. */
        private fun lane(bytes: ByteArray, at: Int): Long {
            var lane = 0L
            for (index in LANE_BYTES - 1 downTo 0) {
                lane = lane shl BYTE_BITS or (bytes[at + index].toLong() and BYTE_MASK)
            }
            return lane
        }

        /** Keccak-f[1600]: the rounds of θ, ρ, π, χ and ι over [state]. */
        private fun permute(state: LongArray) {
            val columns = LongArray(SIDE)
            val moved = LongArray(LANES)
            for (round in 0 until ROUNDS) {
                for (x in 0 until SIDE) columns[x] = (0 until SIDE).fold(0L) { sum, y -> sum xor state[x + SIDE * y] }
                for (lane in 0 until LANES) {
                    val x = lane % SIDE
                    state[lane] = state[lane] xor columns[(x + SIDE - 1) % SIDE] xor
                        java.lang.Long.rotateLeft(columns[(x + 1) % SIDE], 1)
                }
                for (lane in 0 until LANES) {
                    moved[PLACES[lane]] = java.lang.Long.rotateLeft(state[lane], ROTATIONS[lane])
                }
                for (lane in 0 until LANES) {
                    val x = lane % SIDE
                    val row = lane - x
                    state[lane] = moved[lane] xor (moved[row + (x + 1) % SIDE].inv() and moved[row + (x + 2) % SIDE])
                }
                state[0] = state[0] xor ROUND_CONSTANTS[round]
            }
        }
    }
}
