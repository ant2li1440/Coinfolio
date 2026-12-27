package com.coinfolio.portfolio

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What the swap form fills in: a price in six significant digits ([SwapPrice.digits]) and the coins a value buys at
 * a price, to a satoshi, rounded half up ([SwapPrice.coins]); each without trailing zeros or an exponent, and nothing
 * where there is no number to show.
 */
class SwapPriceTest {
    @Test fun aPriceIsShownInSixSignificantDigits() {
        val shown = listOf(18.70234567, 0.006678912, 3_400.0, 68_412.37, 0.0000001).map(SwapPrice::digits)
        assertEquals(listOf("18.7023", "0.00667891", "3400", "68412.4", "0.0000001"), shown)
    }

    @Test fun noPriceIsShownAsNothing() {
        val none = listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY).map(SwapPrice::digits)
        assertEquals(listOf("", "", "", ""), none)
    }

    @Test fun theCoinsAValueBuysAreCountedToASatoshi() {
        assertEquals("0.33333333", SwapPrice.coins(1.0, 3.0))
        assertEquals("Half up", "0.66666667", SwapPrice.coins(2.0, 3.0))
        assertEquals("No trailing zeros", "2", SwapPrice.coins(6_800.0, 3_400.0))
        assertEquals("No exponent", "7000000000", SwapPrice.coins(7_000.0, 0.000001))
        assertEquals("Worth nothing: none", "0", SwapPrice.coins(0.0, 5.0))
    }

    @Test fun withoutAValueOrAPriceThereAreNoCoins() {
        val none = listOf(6_000.0 to 0.0, 6_000.0 to Double.NaN, Double.NaN to 5.0, -1.0 to 5.0, 6_000.0 to -5.0)
        assertEquals(List(none.size) { "" }, none.map { (value, price) -> SwapPrice.coins(value, price) })
    }

    /** «Макс» gives what is held to the last digit, as it is written: nothing is left after it. */
    @Test fun allOfTheCoinsAreGivenToTheLastDigit() {
        val held = listOf(0.1, 0.4496, 12.0, 0.00000001, 1.2345678901E10, 0.123456789012345)
        val shown = listOf("0.1", "0.4496", "12", "0.00000001", "12345678901", "0.123456789012345")
        assertEquals(shown, held.map(SwapPrice::all))
        assertEquals(held, shown.map { it.toDouble() })
    }
}
