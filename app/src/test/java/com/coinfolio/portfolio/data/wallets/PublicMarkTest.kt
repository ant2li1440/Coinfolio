package com.coinfolio.portfolio.data.wallets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Marks of addresses and transactions: one for each, however it is written, and none that shows it. */
class PublicMarkTest {
    private val evm = "0x52908400098527886E0F7030069857D2E4169EE7"

    @Test fun oneAddressWrittenInTwoWays() {
        assertEquals(PublicMark.ofAddress(evm), PublicMark.ofAddress(" ${evm.lowercase()} "))
        val sui = PublicMark.ofAddress("0x" + "0".repeat(62) + "02")
        assertEquals("Sui leaves out the zeros a number begins with", sui, PublicMark.ofAddress("0x2"))
        val bitcoin = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
        assertEquals("Bitcoin's of this kind may be written large", PublicMark.ofAddress(bitcoin),
            PublicMark.ofAddress(bitcoin.uppercase()))
        val ton = listOf(
            "EQDtFpEwcFAEcRe5mLVh2N6C0x-_hJEM7W61_JLnSF74p4q2",
            "UQDtFpEwcFAEcRe5mLVh2N6C0x-_hJEM7W61_JLnSF74p9dz",
        )
        assertEquals("TON's with the two flags", 1, ton.map(PublicMark::ofAddress).toSet().size)
    }

    @Test fun twoAddressesAreTwo() {
        val addresses = listOf(evm, evm.dropLast(1) + "8", "0x2", "0x3", "rEb8TK3gBgk5auZkwc6sHnwrGVJH8DuaLh",
            "reb8TK3gBgk5auZkwc6sHnwrGVJH8DuaLh", "7vYi", "7vYI")

        assertEquals(addresses.size, addresses.map(PublicMark::ofAddress).toSet().size)
        assertNotEquals("An address is not taken for one of a longer kind", PublicMark.ofAddress(evm),
            PublicMark.ofAddress("0x" + "0".repeat(24) + evm.drop(2)))
    }

    @Test fun transactions() {
        val hash = "b5ef8c13b968a406cc62a93a8bd80f9e9a906ef1b3fcf20a2e48573c17659268"

        assertEquals(PublicMark.ofTransaction(hash), PublicMark.ofTransaction(" 0X${hash.uppercase()}"))
        assertNotEquals(PublicMark.ofTransaction(hash), PublicMark.ofTransaction(hash.dropLast(1)))
    }

    @Test fun nothingHasNoMark() {
        assertNull(PublicMark.ofAddress("  "))
        assertNull(PublicMark.ofTransaction(""))
        assertNull(PublicMark.ofTransaction("0x"))
    }

    @Test fun aMarkShowsNoAddress() {
        val mark = PublicMark.ofAddress(evm)!!

        assertEquals("Sixteen bytes", 32, mark.length)
        assertFalse(evm.contains(mark.take(8), ignoreCase = true))
        assertEquals("The same in every version of the app: files keep it", "c55e73f421578a751aad79a4a4d15f98", mark)
    }
}
