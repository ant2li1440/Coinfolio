package com.coinfolio.portfolio.data.wallets

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the addresses of a wallet hold together: a coin is told by its network and contract, never by its ticker; what
 * did not answer keeps its last coins; and a worth is said only when it says something.
 */
class WalletHoldingsTest {
    private fun read(network: Network, vararg held: Holding, unlisted: Int = 0) =
        NetworkReading.Read(network, held.toList(), unlisted)

    private fun holding(coin: Coin, amount: String, contract: String? = null) =
        Holding(coin, BigDecimal(amount), contract)

    private fun WalletHoldings.told() = coins.map { "${it.key} ${it.amount.stripTrailingZeros().toPlainString()}" }

    @Test fun theSameCoinOfOneNetworkIsAddedUpAndOfAnotherNetworkIsNot() {
        val first = AddressReading(AT, listOf(
            read(Network.ETHEREUM, holding(ETH, "1.25"), holding(USDC, "10", "0xA0")),
            read(Network.BASE, holding(ETH, "2")),
        ))
        val more = read(Network.ETHEREUM, holding(ETH, "0.75"), holding(USDC, "5", "0xA0"))
        val second = AddressReading(AT - 1, listOf(more))

        val held = WalletHoldings.of(listOf(first, second))

        assertEquals(listOf("ETHEREUM: 2", "ETHEREUM:0xA0 15", "BASE: 2"), held.told())
        assertEquals("As old as the oldest of it", AT - 1, held.readAt)
        assertEquals(false, held.unread)
    }

    /** Two tokens that both call themselves USDC, on one network: two coins, the one with the known price apart. */
    @Test fun tokensWithOneTickerAndTwoContractsAreTwoCoins() {
        val fake = Coin("USDC", "fake-usdc", 6)
        val held = WalletHoldings.of(listOf(AddressReading(AT, listOf(
            read(Network.BSC, holding(USDC, "10", "0xA0"), holding(fake, "1000", "0xB0")),
        ))))

        assertEquals(listOf("BSC:0xA0 10", "BSC:0xB0 1000"), held.told())
        assertEquals(10.0, held.worth(PRICES)!!, 0.0)
        assertEquals(listOf("USDC"), held.unpriced(PRICES))
    }

    /** Kept by a version before contracts were: 10 USDC are not 10 ETH, and not worth as much. */
    @Test fun aTokenKeptWithoutItsContractIsNotTheNetworksOwnCoin() {
        val held = WalletHoldings.of(listOf(AddressReading(AT, listOf(
            read(Network.ETHEREUM, holding(ETH, "1"), holding(USDC, "10")),
        ))))
        assertEquals(listOf("ETHEREUM: 1", "ETHEREUM:usd-coin 10"), held.told())
        assertEquals(PRICES.usd.getValue("ethereum") + 10, held.worth(PRICES)!!, 0.0)
    }

    @Test fun nothingOfACoinIsNoCoin() {
        val held = WalletHoldings.of(listOf(AddressReading(AT, listOf(read(Network.BASE, holding(ETH, "0"))))))
        assertEquals(emptyList<WalletCoin>(), held.coins)
        assertEquals("Read, and empty: worth nothing", 0.0, held.worth(PRICES)!!, 0.0)
        assertEquals("Even before any price is known", 0.0, held.worth(null)!!, 0.0)
    }

    /** A network that did not answer keeps the coins it gave last; one that never answered leaves the worth unsaid. */
    @Test fun aNetworkThatDidNotAnswerKeepsItsLastCoins() {
        val last = LastRead(AT - 5, listOf(holding(ETH, "3")))
        val kept = NetworkReading.Failed(Network.ETHEREUM, "HTTP 503", last)
        val never = NetworkReading.Failed(Network.BASE, "HTTP 503")

        val held = WalletHoldings.of(listOf(AddressReading(AT, listOf(kept, never))))
        assertEquals(listOf("ETHEREUM: 3"), held.told())
        assertEquals(listOf(kept, never), held.failed)
        assertEquals("What is known is worth telling", 9_000.0, held.worth(PRICES)!!, 0.0)

        assertNull(WalletHoldings.of(listOf(AddressReading(AT, listOf(never)))).worth(PRICES))
        assertNull("Held, but without any price", held.worth(null))
        assertEquals(listOf("ETH"), held.unpriced(null))
    }

    @Test fun anAddressNeverReadIsSaidAndLeavesAnEmptyWorthUnsaid() {
        val empty = AddressReading(AT, listOf(read(Network.SOLANA, unlisted = 2)))
        val held = WalletHoldings.of(listOf(empty, null))
        assertTrue(held.unread)
        assertEquals(2, held.unlisted)
        assertNull(held.worth(PRICES))

        val none = WalletHoldings.of(listOf(null))
        assertNull(none.readAt)
        assertTrue(none.unread)
    }

    private companion object {
        const val AT = 1_765_641_600_000L
        val ETH = Network.ETHEREUM.coin
        val USDC = Coin("USDC", "usd-coin", 6)
        val PRICES = WalletPrices(AT, mapOf("ethereum" to 3_000.0, "usd-coin" to 1.0))
    }
}
