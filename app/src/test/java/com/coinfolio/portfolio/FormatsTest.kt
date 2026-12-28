package com.coinfolio.portfolio

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatsTest {
    @After fun reset() { Formats.rounded = false }

    @Test fun moneyUsesOneStyle() {
        assertEquals("$12 835,50", Formats.money(12835.5))
        assertEquals("−$838,53", Formats.money(-838.53))
        assertEquals("+$32,40", Formats.signedMoney(32.4))
        assertEquals("−$1 180,26", Formats.signedMoney(-1180.26))
        assertEquals("$0,00", Formats.signedMoney(0.0))
        assertEquals("$0,00001234", Formats.money(0.00001234))
        assertEquals("−59,98%", Formats.signedPercent(-59.98))
        assertEquals("+36,36%", Formats.signedPercent(36.36))
        assertEquals("—", Formats.money(Double.NaN))
    }

    /**
     * An amount in its own currency: `$`, `€`, `₽` and `₿` as before; any other currency of a purchase by its code
     * after the amount. A minus before it below zero, none for what shows as zero.
     */
    @Test fun anAmountInItsOwnCurrencyHasItsSignOrCode() {
        assertEquals("$1\u202F500,00", Formats.moneyIn(1500.0, "USD"))
        assertEquals("€920,00", Formats.moneyIn(920.0, "EUR"))
        assertEquals("1\u202F500,00 ₽", Formats.moneyIn(1500.0, "RUB"))
        assertEquals("4\u202F120,50 ILS", Formats.moneyIn(4120.5, "ILS"))
        assertEquals("−6,50 ILS", Formats.moneyIn(-6.5, "ILS"))
        assertEquals("−€6,50", Formats.moneyIn(-6.5, "EUR"))
        assertEquals("0,00 JPY", Formats.moneyIn(-0.0, "JPY"))
        assertEquals("—", Formats.moneyIn(Double.NaN, "ILS"))
        Formats.numbers = Language.EN.numbers
        try {
            assertEquals("12,000.00 JPY", Formats.moneyIn(12000.0, "JPY"))
        } finally { Formats.numbers = Language.RU.numbers }
    }

    @Test fun roundingDropsCentsAndDecimalsOnlyWhereTheyDoNotMatter() {
        Formats.rounded = true
        assertEquals("$12 836", Formats.money(12835.5))
        assertEquals("−$839", Formats.signedMoney(-838.53))
        assertEquals("$9,99", Formats.money(9.99))
        assertEquals("−60%", Formats.signedPercent(-59.98))
        assertEquals("+4,2%", Formats.signedPercent(4.23))
        assertEquals("$59 613", Formats.price(59612.76))
        assertEquals("$0,0012", Formats.price(0.00123))
    }

    @Test fun coinPricesKeepTheirPrecision() {
        assertEquals("$68\u202F400,00", Formats.unitPrice(68400.0))
        assertEquals("$0,0123", Formats.unitPrice(0.0123))
        assertEquals("—", Formats.unitPrice(null))
        assertEquals("—", Formats.unitPrice(Double.NaN))
        assertEquals("—", Formats.unitPrice(0.0))
        Formats.numbers = Language.EN.numbers
        try {
            assertEquals("$0.00001234", Formats.unitPrice(0.000012344))
            assertEquals("$1.2E-15", Formats.unitPrice(1.2e-15))
        } finally { Formats.numbers = Language.RU.numbers }
    }

    @Test fun pricesBelowACentAreInTheDisplayCurrencyWithItsDecimalMark() {
        assertEquals("$0,00001234", Formats.unitPrice(0.000012344))
        assertEquals("$1,2E-15", Formats.unitPrice(1.2e-15))
        Formats.rates = mapOf("RUB" to 90.0, "EUR" to 0.9, "BTC" to 1 / 50000.0)
        try {
            Formats.currency = "RUB"
            assertEquals("0,001111 ₽", Formats.unitPrice(0.000012344))
            assertEquals("0,4500 ₽", Formats.unitPrice(0.005))
            Formats.currency = "EUR"
            assertEquals("€0,00001111", Formats.unitPrice(0.000012344))
            Formats.currency = "BTC"
            assertEquals("₿0,00012345", Formats.unitPrice(6.1725))
            assertEquals("₿0,00002469", Formats.unitPrice(1.2345))
            assertEquals("₿246,9E-12", Formats.unitPrice(0.000012344))
            Formats.numbers = Language.EN.numbers
            Formats.currency = "RUB"
            assertEquals("0.001111 ₽", Formats.unitPrice(0.000012344))
        } finally { Formats.currency = "USD"; Formats.rates = emptyMap(); Formats.numbers = Language.RU.numbers }
    }

    /** The sign of the currency amounts are shown in, or its code; dollars while the chosen one has no rate yet. */
    @Test fun theSignOfTheCurrencyAmountsAreShownIn() {
        assertEquals("$", Formats.sign())
        Formats.rates = mapOf("RUB" to 90.0, "EUR" to 0.9, "BTC" to 1 / 50000.0, "ILS" to 3.7)
        try {
            Formats.currency = "EUR"
            assertEquals("€", Formats.sign())
            Formats.currency = "RUB"
            assertEquals("₽", Formats.sign())
            Formats.currency = "BTC"
            assertEquals("₿", Formats.sign())
            Formats.currency = "ILS"
            assertEquals("ILS", Formats.sign())
            assertEquals("37,00 ILS", Formats.money(10.0))
            Formats.currency = "GBP"
            assertEquals("$", Formats.sign())
        } finally { Formats.currency = "USD"; Formats.rates = emptyMap() }
    }

    /** A coin's price in the display currency at its rate: four decimals below one, eight in bitcoin. */
    @Test fun coinPricesAreShownInTheDisplayCurrency() {
        Formats.rates = mapOf("RUB" to 90.0, "EUR" to 0.9, "BTC" to 1 / 50000.0)
        try {
            Formats.currency = "RUB"
            assertEquals("6\u202F156\u202F000,00 ₽", Formats.price(68400.0))
            assertEquals("0,4500 ₽", Formats.price(0.005))
            Formats.currency = "EUR"
            assertEquals("€61\u202F560,00", Formats.price(68400.0))
            Formats.currency = "BTC"
            assertEquals("₿1,36800000", Formats.price(68400.0))
            Formats.rounded = true
            Formats.currency = "RUB"
            assertEquals("6\u202F156\u202F000 ₽", Formats.price(68400.0))
            assertEquals("—", Formats.price(0.0))
        } finally { Formats.currency = "USD"; Formats.rates = emptyMap() }
    }

    /**
     * A coin's price in the currency a purchase was paid in: the precision of [Formats.unitPrice], in that currency
     * whatever the display currency, and a dash for no price.
     */
    @Test fun aPriceInTheDealCurrencyKeepsItsPrecisionAndItsCurrency() {
        assertEquals("€48\u202F000,00", Formats.unitPriceIn(48000.0, "EUR"))
        assertEquals("0,1234 GBP", Formats.unitPriceIn(.1234, "GBP"))
        assertEquals("0,00001234 JPY", Formats.unitPriceIn(.000012344, "JPY"))
        assertEquals("—", Formats.unitPriceIn(0.0, "EUR"))
        assertEquals("—", Formats.unitPriceIn(-1.0, "EUR"))
        assertEquals("—", Formats.unitPriceIn(Double.NaN, "EUR"))
        Formats.rates = mapOf("RUB" to 90.0)
        try {
            Formats.currency = "RUB"
            assertEquals("€2,50", Formats.unitPriceIn(2.5, "EUR"))
            Formats.rounded = true
            assertEquals("€59\u202F613", Formats.unitPriceIn(59612.76, "EUR"))
            Formats.numbers = Language.EN.numbers
            assertEquals("0.1234 GBP", Formats.unitPriceIn(.1234, "GBP"))
        } finally { Formats.currency = "USD"; Formats.rates = emptyMap(); Formats.numbers = Language.RU.numbers }
    }

    @Test fun compactAmounts() {
        assertEquals("$12,8K", Formats.compact(12835.0))
        assertEquals("−$1,6K", Formats.compact(-1600.0))
        assertEquals("$950", Formats.compact(950.0))
    }

    /** A chart's axis mark shows every decimal its step needs and no more: `$1,25K`, not `$1,2K`. */
    @Test fun axisMarksShowTheDecimalsTheirStepNeeds() {
        assertEquals("$1K", Formats.compactMark(1000.0, 250.0))
        assertEquals("$1,25K", Formats.compactMark(1250.0, 250.0))
        assertEquals("$750", Formats.compactMark(750.0, 250.0))
        assertEquals("$102,5K", Formats.compactMark(102_500.0, 2_500.0))
        assertEquals("−$1,5M", Formats.compactMark(-1_500_000.0, 500_000.0))
        assertEquals("$10,5", Formats.compactMark(10.5, 0.5))
        assertEquals("$1\u202F005", Formats.compactMark(1005.0, 5.0))
        assertEquals("$0", Formats.compactMark(0.0, 0.25))
        assertEquals(0, Formats.markDecimals(25.0))
        assertEquals(1, Formats.markDecimals(2.5))
        assertEquals(2, Formats.markDecimals(0.25))
    }

    /** In another currency an axis is marked at its round amounts, worked out from dollars. */
    @Test fun axisMarksInAnotherCurrency() {
        Formats.rates = mapOf("RUB" to 92.5)
        try {
            Formats.currency = "RUB"
            assertEquals("1,25M ₽", Formats.compactMark(1_250_000 / 92.5, 250_000 / 92.5))
        } finally { Formats.currency = "USD"; Formats.rates = emptyMap() }
    }

    @Test fun displayCurrenciesConvertFromUsd() {
        Formats.rates = mapOf("RUB" to 90.0, "EUR" to 0.9, "BTC" to 1 / 50000.0)
        try {
            Formats.currency = "RUB"
            assertEquals("9\u202F000,00 ₽", Formats.money(100.0))
            Formats.currency = "EUR"
            assertEquals("€90,00", Formats.money(100.0))
            Formats.currency = "BTC"
            assertEquals("₿0,002000", Formats.money(100.0))
            assertEquals(100.0, Formats.toUsd(9000.0, "RUB")!!, 1e-9)
            Formats.rates = emptyMap()
            Formats.currency = "RUB"
            assertEquals("$100,00", Formats.money(100.0)) // no rate yet: stays in USD
        } finally { Formats.currency = "USD"; Formats.rates = emptyMap() }
    }

    /**
     * Ether is a coin amounts are shown in, as bitcoin is: its sign before the number, six decimals below one coin and
     * four from it, a coin's price to eight decimals (four significant digits below Ξ0,0001), and no thousands.
     */
    @Test fun amountsInEtherAreShownAsInBitcoin() {
        Formats.rates = mapOf("EUR" to 0.9, "BTC" to 1 / 50000.0, "ETH" to 1 / 2500.0)
        try {
            Formats.currency = "ETH"
            assertEquals("Ξ", Formats.sign())
            assertEquals("Ξ0,040000", Formats.money(100.0))
            assertEquals("Ξ2,0000", Formats.money(5000.0))
            assertEquals("${Formats.MINUS}Ξ0,040000", Formats.money(-100.0))
            assertEquals("Ξ27,36000000", Formats.price(68400.0))
            assertEquals("Ξ0,00020000", Formats.unitPrice(0.5))
            assertEquals("Ξ0,00002", Formats.unitPrice(0.05))
            assertEquals("Ξ2\u202F000,00", Formats.compact(5_000_000.0))
            assertEquals("Ξ0,0400", Formats.compact(100.0))
            assertEquals("a chart's mark", "Ξ2\u202F000", Formats.compactMark(5_000_000.0, 2_500_000.0))
            assertEquals("Ξ1,500000", Formats.moneyIn(1.5, "ETH"))
            assertEquals(5000.0, Formats.toUsd(2.0, "ETH")!!, 1e-9)
            Formats.rates = mapOf("BTC" to 1 / 50000.0)
            assertEquals("no rate yet: stays in USD", "$100,00", Formats.money(100.0))
        } finally { Formats.currency = "USD"; Formats.rates = emptyMap() }
        assertEquals(listOf(true, true, false, false), listOf("BTC", "ETH", "USD", "EUR").map(Formats::coin))
    }
}
