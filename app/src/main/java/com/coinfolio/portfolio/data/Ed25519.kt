package com.coinfolio.portfolio.data

import java.math.BigInteger
import java.security.MessageDigest

private const val SIZE = 32
private const val FIELD_BITS = 255
private const val FIELD_LESS = 19L
private const val ORDER_BITS = 252
private const val D_TOP = -121665L
private const val D_BOTTOM = 121666L
private const val CLEAR_LOW = 0xF8
private const val CLEAR_TOP = 0x7F
private const val SET_TOP = 0x40

/**
 * Ed25519 signatures (RFC 8032), for Coinbase keys of that kind. Android has no Ed25519 of its own on the versions the
 * app runs on, so it is worked out here after the RFC's reference code (section 6). Only signing is needed. It does not
 * take the same time for every key: the key never leaves the phone, and only code on the phone could time it.
 */
internal object Ed25519 {
    private val P = BigInteger.ONE.shiftLeft(FIELD_BITS) - BigInteger.valueOf(FIELD_LESS)
    private val Q = BigInteger.ONE.shiftLeft(ORDER_BITS) + BigInteger("27742317777372353535851937790883648493")
    private val D = (BigInteger.valueOf(D_TOP) * BigInteger.valueOf(D_BOTTOM).modInverse(P)).mod(P)
    private val TWO = BigInteger.valueOf(2)
    private val BASE = point(
        BigInteger("15112221349535400772501151409588531511454012693041857206046113283949847762202"),
        BigInteger("46316835694926478169428394003475163141307993866256225615783033603165251855960"),
    )
    private val NEUTRAL = Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)

    /** A point in extended coordinates: x = X/Z, y = Y/Z, x·y = T/Z. */
    private class Point(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger)

    private fun point(x: BigInteger, y: BigInteger) = Point(x, y, BigInteger.ONE, x * y % P)

    private fun add(a: Point, b: Point): Point {
        val pa = (a.y - a.x) * (b.y - b.x) % P
        val pb = (a.y + a.x) * (b.y + b.x) % P
        val pc = TWO * a.t * b.t * D % P
        val pd = TWO * a.z * b.z % P
        val e = pb - pa
        val f = pd - pc
        val g = pd + pc
        val h = pb + pa
        return Point(e * f % P, g * h % P, f * g % P, e * h % P)
    }

    private fun times(scalar: BigInteger, base: Point): Point {
        var out = NEUTRAL
        var doubled = base
        for (bit in 0 until scalar.bitLength()) {
            if (scalar.testBit(bit)) out = add(out, doubled)
            doubled = add(doubled, doubled)
        }
        return out
    }

    private fun compress(p: Point): ByteArray {
        val inverse = p.z.modInverse(P)
        val x = (p.x * inverse).mod(P)
        val y = (p.y * inverse).mod(P)
        return little(if (x.testBit(0)) y.setBit(FIELD_BITS) else y)
    }

    /** The secret scalar of [seed] (its hash's first half, clamped) and the hash's second half. */
    private fun expand(seed: ByteArray): Pair<BigInteger, ByteArray> {
        val h = sha512(seed)
        val a = h.copyOfRange(0, SIZE)
        a[0] = (a[0].toInt() and CLEAR_LOW).toByte()
        a[SIZE - 1] = (a[SIZE - 1].toInt() and CLEAR_TOP or SET_TOP).toByte()
        return number(a) to h.copyOfRange(SIZE, 2 * SIZE)
    }

    /** The 32-byte public key of the 32-byte private key [seed]. */
    fun publicKey(seed: ByteArray): ByteArray = compress(times(expand(seed).first, BASE))

    /** The 64-byte signature of [message] with the 32-byte private key [seed]. */
    fun sign(seed: ByteArray, message: ByteArray): ByteArray {
        val (a, prefix) = expand(seed)
        val pub = compress(times(a, BASE))
        val r = number(sha512(prefix + message)) % Q
        val point = compress(times(r, BASE))
        val k = number(sha512(point + pub + message)) % Q
        return point + little((r + k * a) % Q)
    }

    private fun sha512(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-512").digest(data)

    /** A little-endian number. */
    private fun number(bytes: ByteArray) = BigInteger(1, bytes.reversedArray())

    /** [n] (below 2^256) as 32 little-endian bytes. */
    private fun little(n: BigInteger): ByteArray {
        val big = n.toByteArray().takeLast(SIZE).toByteArray()
        return (ByteArray(SIZE - big.size) + big).reversedArray()
    }
}
