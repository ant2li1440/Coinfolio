package com.coinfolio.portfolio.data.wallets

import java.math.BigDecimal
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the coins on an address are worth, and the prices' text on the phone. */
class WalletPricesTest {
    private fun holding(coin: Coin, amount: String) = Holding(coin, BigDecimal(amount))

    /**
     * Every coin held with a price counts, on every network that was read, ETH on Ethereum and on Arbitrum alike;
     * a coin held without a price is named once; a coin not held needs no price; a network that did not answer
     * counts as it was last known.
     */
    @Test fun anAddressIsWorthWhatItsPricedCoinsAre() {
        val usdc = Coin("USDC", "usd-coin", USDC_DECIMALS)
        val pepe = Coin("PEPE", "pepe", ETH_DECIMALS)
        val reading = AddressReading(
            AT,
            listOf(
                NetworkReading.Read(
                    Network.ETHEREUM,
                    listOf(holding(ETH, "1.5"), holding(usdc, "10.000000"), holding(pepe, "1000")),
                ),
                NetworkReading.Read(Network.ARBITRUM, listOf(holding(ETH, "0.25"), holding(pepe, "1"))),
                NetworkReading.Failed(
                    Network.BASE,
                    "Timed out",
                    LastRead(AT - 1, listOf(holding(ETH, "2"), holding(usdc, "5"))),
                ),
                NetworkReading.Read(Network.BSC, listOf(holding(BNB, "0.000000000000000000"))),
            ),
        )
        val prices = WalletPrices(AT, mapOf("ethereum" to ETH_USD, "usd-coin" to 1.0))

        val worth = prices.worth(reading)

        assertEquals(3.75 * ETH_USD + 15.0, worth.usd, CENT)
        assertEquals(listOf("PEPE"), worth.unpriced)
    }

    @Test fun anAddressWithNothingIsWorthNothing() {
        val reading = AddressReading(AT, listOf(NetworkReading.Read(Network.BITCOIN, listOf(holding(BTC, "0E-8")))))

        assertEquals(WalletPrices.Worth(0.0, emptyList()), WalletPrices(AT, emptyMap()).worth(reading))
    }

    /** Written as version 1 and read back the same; [VERSION_ONE] is read into the same prices. */
    @Test fun pricesComeBackFromTheirText() {
        val prices = WalletPrices(AT, mapOf("bitcoin" to BTC_USD, "usd-coin" to 0.9998, "pepe" to 0.000_009_87))

        assertEquals(prices, WalletPrices.decode(WalletPrices.encode(prices)))
        val read = requireNotNull(WalletPrices.decode(VERSION_ONE))
        assertEquals(WalletPrices(AT, mapOf("bitcoin" to BTC_USD, "ethereum" to ETH_USD)), read)
        assertTrue(JSONObject(VERSION_ONE).similar(JSONObject(WalletPrices.encode(read))))
    }

    /** A damaged text gives no prices (they are fetched again); a price that is not a positive number is left out. */
    @Test fun aDamagedTextGivesNoPrices() {
        listOf(
            null,
            "",
            "[]",
            VERSION_ONE.replace("\"version\": 1", "\"version\": 2"),
            VERSION_ONE.replace("\"at\": $AT,", ""),
            """{"version": 1, "at": $AT}""",
        ).forEach { assertNull(it, WalletPrices.decode(it)) }
        val odd = VERSION_ONE.replace("\"ethereum\": $ETH_USD", "\"ethereum\": 0, \"dai\": -1, \"x\": \"cheap\"")
        assertEquals(WalletPrices(AT, mapOf("bitcoin" to BTC_USD)), WalletPrices.decode(odd))
    }

    private companion object {
        const val AT = 1_765_641_600_000L
        const val CENT = 0.005
        const val ETH_USD = 3_150.25
        const val BTC_USD = 92_480.5
        const val USDC_DECIMALS = 6
        const val ETH_DECIMALS = 18
        val ETH = Network.ETHEREUM.coin
        val BNB = Network.BSC.coin
        val BTC = Network.BITCOIN.coin

        /** Prices of version 1, written by hand from the description in [WalletPrices]. */
        val VERSION_ONE = """{"version": 1, "at": $AT, "usd": {"bitcoin": $BTC_USD, "ethereum": $ETH_USD}}"""
    }
}
