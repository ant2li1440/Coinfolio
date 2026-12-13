package com.coinfolio.portfolio.data.wallets

import org.junit.Assert.assertEquals
import org.junit.Test

/** Keccak-256 with Ethereum's padding; the digests were computed with pycryptodome's keccak (digest_bits=256). */
class KeccakTest {
    private fun hex(input: ByteArray): String = Keccak.hash(input).joinToString("") { "%02x".format(it) }

    @Test fun shortInputsHashAsEthereumHashesThem() {
        assertEquals("c5d2460186f7233c927e7db2dcc703c0e500b653ca82273b7bfad8045d85a470", hex(ByteArray(0)))
        assertEquals("4e03657aea45a94fc7d47ba826c8d667c0d1e6e33a64a036ec44f58fa12d6c45", hex("abc".toByteArray()))
    }

    /** One byte short of a block, a whole block, one byte over, and more than one block: the padding at each. */
    @Test fun inputsAroundABlockOf136Bytes() {
        val digests = mapOf(
            135 to "34367dc248bbd832f4e3e69dfaac2f92638bd0bbd18f2912ba4ef454919cf446",
            136 to "a6c4d403279fe3e0af03729caada8374b5ca54d8065329a3ebcaeb4b60aa386e",
            137 to "d869f639c7046b4929fc92a4d988a8b22c55fbadb802c0c66ebcd484f1915f39",
            200 to "96ea54061def936c4be90b518992fdc6f12f535068a256229aca54267b4d084d",
        )
        assertEquals(digests, digests.mapValues { (size, _) -> hex(ByteArray(size) { 'a'.code.toByte() }) })
    }
}
