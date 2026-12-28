package com.coinfolio.portfolio.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The portfolio's assets with what the exchanges hold, to the cent: the exchanges add to the value and to the list,
 * each coin once, and leave what is invested and the result as the portfolio's records count them.
 */
class AssetListGoldenTest {
    /** Two bitcoin bought for 40 000; ten solana bought for 1 000 and all sold for 1 500. */
    private val purchases = listOf(
        Portfolio.Purchase("a", "bitcoin", 2.0, 20_000.0, "2024-01-10", 40_000.0),
        Portfolio.Purchase("b", "solana", 10.0, 100.0, "2024-02-01", 1_000.0),
    )
    private val operations = listOf(
        Portfolio.BalanceOperation.sale("s", "solana", 10.0, 150.0, 1_500.0, "2024-06-01", ""),
    )
    private val quotes = mapOf("bitcoin" to 30_000.0, "solana" to 150.0)
    private val ranks = mapOf("bitcoin" to 1, "ethereum" to 2, "tether" to 3, "solana" to 5)

    private val recorded: PortfolioAnalytics.Snapshot =
        PortfolioAnalytics.calculate(Portfolio.holdings(purchases, operations), quotes, ranks)

    /** Binance: 1 BTC, 10 ETH, 500.5 USDT, 2 SOL and 3 of a token it does not price. OKX: 5 ETH. */
    private val balances = listOf(
        ExchangeBalance("binance", "BTC", 1.0, 30_100.0),
        ExchangeBalance("binance", "ETH", 10.0, 2_000.0),
        ExchangeBalance("binance", "USDT", 500.5, 1.0),
        ExchangeBalance("binance", "XYZ", 3.0, null),
        ExchangeBalance("binance", "SOL", 2.0, 151.0),
        ExchangeBalance("okx", "ETH", 5.0, 2_001.0),
    )

    private val coins = CoinOfTicker { ticker ->
        mapOf("BTC" to "bitcoin", "ETH" to "ethereum", "SOL" to "solana", "USDT" to "tether")[ticker]
    }

    private fun list(held: List<ExchangeBalance> = balances, of: PortfolioAnalytics.Snapshot = recorded) =
        AssetList.of(of, held, coins, ranks)

    private fun AssetList.line(key: String) = lines.single { it.key == key }

    @Test fun theRecordsAloneCountAsBefore() {
        assertEquals(60_000.0, recorded.totalValue, 0.0)
        assertEquals(40_000.0, recorded.invested, 0.0)
        // 20 000 on the bitcoin held and 500 realised on the solana sold.
        assertEquals(20_500.0, recorded.totalProfit, 0.0)
    }

    @Test fun theExchangesAddToTheValueAndLeaveWhatIsInvestedAndTheResultAlone() {
        val list = list()

        // 30 100 + 20 000 + 500.50 + 302 on Binance, 10 005 on OKX.
        assertEquals(60_907.5, list.heldValue, 0.0)
        assertEquals(120_907.5, list.value!!, 0.0)
        assertSame(recorded, list.recorded)
        assertEquals(40_000.0, list.recorded.invested, 0.0)
        assertEquals(20_500.0, list.recorded.totalProfit, 0.0)
        assertTrue(list.held)
    }

    @Test fun theLinesAddUpToTheValue() {
        val list = list()

        assertEquals(list.value!!, list.lines.sumOf { it.value ?: 0.0 }, 1e-9)
    }

    /** A wallet knows which coin it holds: a token calling itself BTC is not bitcoin, and any coin has its line. */
    @Test fun aBalanceThatNamesItsCoinIsOfThatCoinWhateverItsTicker() {
        val list = list(
            listOf(
                ExchangeBalance("wallet/1", "BTC", 1.0, 0.5, coin = "bitcoin-fake"),
                ExchangeBalance("wallet/1", "ETH", 1.0, 2_000.0, coin = "ethereum"),
                ExchangeBalance("okx", "ETH", 5.0, 2_001.0),
                ExchangeBalance("wallet/2", "LINK", 3.0, 20.0, coin = "chainlink"),
            ),
        )

        assertEquals(emptyList<ExchangeBalance>(), list.line("bitcoin").held)
        assertEquals(0.5, list.line("bitcoin-fake").value!!, 0.0)
        assertEquals(listOf("wallet/1", "okx"), list.line("ethereum").held.map { it.exchange })
        assertEquals("chainlink", list.line("chainlink").coin)
        assertEquals(setOf("wallet/1", "okx", "wallet/2"), list.holders)
        assertEquals(60_000.0 + 0.5 + 12_005.0 + 60.0, list.value!!, 0.0)
        assertEquals(emptySet<String>(), list(emptyList()).holders)
    }

    /** 5 ETH on one exchange and 10 ETH on another are 15 ETH; 2 BTC recorded and 1 BTC held are one line too. */
    @Test fun aCoinIsOneLineWhoeverHoldsIt() {
        val list = list()

        assertEquals(listOf("bitcoin", "solana", "ethereum", "tether", "exchange:XYZ"), list.lines.map { it.key })
        val ether = list.line("ethereum")
        assertNull(ether.recorded)
        assertEquals(listOf("binance", "okx"), ether.held.map { it.exchange })
        assertEquals(15.0, ether.heldQuantity, 0.0)
        assertEquals(30_005.0, ether.value!!, 0.0)
        assertEquals("ETH", ether.ticker)
        assertEquals(2, ether.marketRank)

        val bitcoin = list.line("bitcoin")
        assertSame(recorded.rows.single { it.coin == "bitcoin" }, bitcoin.recorded)
        assertEquals(2.0, bitcoin.recorded!!.holding.quantity, 0.0)
        assertEquals(1.0, bitcoin.heldQuantity, 0.0)
        // 2 at the quote of 30 000 and 1 at the exchange's 30 100.
        assertEquals(90_100.0, bitcoin.value!!, 0.0)
        assertEquals(30_100.0, bitcoin.heldValue!!, 0.0)
        // The result of the coin is that of its records.
        assertEquals(20_000.0, bitcoin.recorded!!.profit, 0.0)
        assertEquals(1, bitcoin.marketRank)
    }

    /** Two exchanges with two prices: one of the asset is priced between them, by how much each holds. */
    @Test fun anAssetHeldIsPricedAsTheExchangesPriceIt() {
        val list = list()

        // 10 at 2 000 and 5 at 2 001: 30 005 for 15.
        assertEquals(30_005.0 / 15, list.line("ethereum").heldPrice!!, 1e-9)
        assertEquals(30_100.0, list.line("bitcoin").heldPrice!!, 0.0)
        assertNull("No exchange prices it", list.line("exchange:XYZ").heldPrice)
        assertNull("No exchange holds it", list(emptyList()).line("bitcoin").heldPrice)
        // What has no price is left out of the price: 2 at 3 000 and 3 unpriced.
        val part = list(
            listOf(ExchangeBalance("binance", "ETH", 2.0, 3_000.0), ExchangeBalance("okx", "ETH", 3.0, null)),
        )
        assertEquals(3_000.0, part.line("ethereum").heldPrice!!, 0.0)
    }

    @Test fun theExchangesThatHoldAnAssetAreNamedOnceEach() {
        val list = list(balances + ExchangeBalance("binance", "ETH", 1.0, 2_000.0))

        assertEquals(listOf("binance", "okx"), list.line("ethereum").exchanges)
        assertEquals(listOf("binance"), list.line("bitcoin").exchanges)
        assertEquals(emptyList<String>(), list(emptyList()).line("bitcoin").exchanges)
    }

    @Test fun aCoinPeggedToDollarsIsHeldAsItself() {
        val tether = list().line("tether")

        assertEquals("USDT", tether.ticker)
        assertEquals(500.5, tether.heldQuantity, 0.0)
        assertEquals(500.5, tether.value!!, 0.0)
    }

    @Test fun aCoinSoldOutAndHeldByAnExchangeIsWorthWhatTheExchangeHolds() {
        val solana = list().line("solana")

        assertTrue(solana.soldOut)
        assertEquals(2.0, solana.heldQuantity, 0.0)
        assertEquals(302.0, solana.value!!, 0.0)
        assertEquals(500.0, solana.recorded!!.holding.realized, 0.0)
    }

    @Test fun anAssetWithoutAPriceIsALineOfItsOwnWorthNothing() {
        val list = list()
        val unknown = list.line("exchange:XYZ")

        assertNull(unknown.coin)
        assertEquals("XYZ", unknown.ticker)
        assertEquals(3.0, unknown.heldQuantity, 0.0)
        assertNull(unknown.heldValue)
        assertNull(unknown.value)
        assertNull(unknown.marketRank)
        assertFalse(unknown.soldOut)
        assertEquals(listOf("XYZ"), list.unpriced)
    }

    /** OKX prices its bitcoin, Kraken does not: the line counts what is priced, and names the ticker. */
    @Test fun aBalanceWithoutAPriceCountsAsNothingNextToAPricedOne() {
        val list = list(
            listOf(ExchangeBalance("okx", "BTC", 1.0, 30_000.0), ExchangeBalance("kraken", "BTC", 4.0, null)),
        )
        val bitcoin = list.line("bitcoin")

        assertEquals(5.0, bitcoin.heldQuantity, 0.0)
        assertEquals(30_000.0, bitcoin.heldValue!!, 0.0)
        assertEquals(90_000.0, bitcoin.value!!, 0.0)
        assertEquals(listOf("BTC"), list.unpriced)
        assertEquals(90_000.0, list.value!!, 0.0)
    }

    @Test fun withoutExchangesTheListIsThePortfoliosOwn() {
        val list = list(emptyList())

        assertEquals(recorded.rows, list.lines.map { it.recorded })
        assertEquals(recorded.rows.map { it.coin }, list.lines.map { it.key })
        assertEquals(recorded.rows.map { it.value }, list.lines.map { it.value })
        assertEquals(recorded.totalValue, list.value)
        assertEquals(0.0, list.heldValue, 0.0)
        assertEquals(emptyList<String>(), list.unpriced)
        assertFalse(list.held)
        for (line in list.lines) {
            assertEquals(emptyList<ExchangeBalance>(), line.held)
            assertNull(line.ticker)
            assertEquals(0.0, line.heldValue!!, 0.0)
        }
    }

    /** With no exchange the lines go as the home page ordered its rows: no list changes for who connects none. */
    @Test fun withoutExchangesTheOrderIsTheHomePagesOwn() {
        val many = PortfolioAnalytics.calculate(
            Portfolio.holdings(
                listOf(
                    Portfolio.Purchase("a", "bitcoin", 1.0, 100.0, "2024-01-10", 100.0),
                    Portfolio.Purchase("b", "ethereum", 1.0, 100.0, "2024-01-10", 100.0),
                    Portfolio.Purchase("c", "solana", 1.0, 100.0, "2024-01-10", 100.0),
                    Portfolio.Purchase("d", "aptos", 1.0, 100.0, "2024-01-10", 100.0),
                    Portfolio.Purchase("e", "tron", 1.0, 100.0, "2024-01-10", 100.0),
                ),
                emptyList(),
            ),
            // Two coins of one value, and two without a quote.
            mapOf("bitcoin" to 500.0, "ethereum" to 700.0, "solana" to 500.0),
            // Two coins without a rank.
            mapOf("bitcoin" to 1, "ethereum" to 2, "tron" to 9),
        )
        val list = list(emptyList(), many)

        for (mode in listOf(PortfolioAnalytics.SORT_SHARE, PortfolioAnalytics.SORT_RANK, "unknown")) {
            assertEquals(mode, PortfolioAnalytics.sorted(many, mode), list.sorted(mode).map { it.recorded })
        }
        assertEquals(
            listOf("ethereum", "bitcoin", "solana", "aptos", "tron"),
            list.sorted(PortfolioAnalytics.SORT_SHARE).map { it.key },
        )
        assertEquals(
            listOf("bitcoin", "ethereum", "tron", "aptos", "solana"),
            list.sorted(PortfolioAnalytics.SORT_RANK).map { it.key },
        )
    }

    @Test fun theLinesAreOrderedByTheirValueWithTheExchanges() {
        assertEquals(
            // 90 100, 30 005, 500.50, 302 and one without a value.
            listOf("bitcoin", "ethereum", "tether", "solana", "exchange:XYZ"),
            list().sorted(PortfolioAnalytics.SORT_SHARE).map { it.key },
        )
    }

    @Test fun theLinesAreOrderedByMarketRankWithTheUnrankedLast() {
        assertEquals(
            listOf("bitcoin", "ethereum", "tether", "solana", "exchange:XYZ"),
            list().sorted(PortfolioAnalytics.SORT_RANK).map { it.key },
        )
        // A rank of zero or less is none.
        val unranked = AssetList.of(recorded, balances, coins, mapOf("ethereum" to 0, "tether" to 4))
        assertNull(unranked.line("ethereum").marketRank)
        assertEquals(4, unranked.line("tether").marketRank)
    }

    /** Dogecoin has no quote: what the portfolio is worth is unknown, as on the home page; the exchanges' part is. */
    @Test fun whileACoinHasNoQuoteTheValueIsUnknown() {
        val unquoted = PortfolioAnalytics.calculate(
            Portfolio.holdings(
                purchases + Portfolio.Purchase("c", "dogecoin", 1_000.0, 0.1, "2024-03-01", 100.0),
                operations,
            ),
            quotes,
            ranks,
        )
        val list = list(balances + ExchangeBalance("okx", "DOGE", 50.0, 0.2), unquoted)

        assertFalse(unquoted.complete)
        assertNull(list.value)
        assertEquals(60_917.5, list.heldValue, 0.0)
        // What is recorded of it has no value, so the line has none either.
        val coinsWithDoge = CoinOfTicker { if (it == "DOGE") "dogecoin" else coins.of(it) }
        val joined = AssetList.of(unquoted, balances + ExchangeBalance("okx", "DOGE", 50.0, 0.2), coinsWithDoge, ranks)
        assertNull(joined.line("dogecoin").value)
        assertEquals(10.0, joined.line("dogecoin").heldValue!!, 0.0)
        assertEquals(40_100.0, joined.recorded.invested, 0.0)
    }

    @Test fun aBalanceOfNothingIsLeftOut() {
        val list = list(
            listOf(
                ExchangeBalance("binance", "ETH", 0.0, 2_000.0),
                ExchangeBalance("binance", "ADA", -1.0, 0.5),
                ExchangeBalance("binance", "DOT", Double.NaN, 5.0),
                ExchangeBalance("binance", "TRX", Double.POSITIVE_INFINITY, 0.1),
            ),
        )

        assertEquals(recorded.rows.map { it.coin }, list.lines.map { it.key })
        assertFalse(list.held)
        assertEquals(recorded.totalValue, list.value)
    }

    @Test fun aPriceThatIsNoneLeavesTheBalanceUnpriced() {
        val list = list(
            listOf(
                ExchangeBalance("binance", "AAA", 1.0, 0.0),
                ExchangeBalance("binance", "BBB", 1.0, -2.0),
                ExchangeBalance("binance", "CCC", 1.0, Double.NaN),
                ExchangeBalance("binance", "DDD", Double.MAX_VALUE, Double.MAX_VALUE),
            ),
        )

        assertEquals(listOf("AAA", "BBB", "CCC", "DDD"), list.unpriced)
        assertEquals(0.0, list.heldValue, 0.0)
        assertEquals(recorded.totalValue, list.value)
        assertNull(ExchangeBalance("binance", "AAA", 1.0, 0.0).price)
        assertNull(ExchangeBalance("binance", "DDD", Double.MAX_VALUE, Double.MAX_VALUE).value)
    }

    @Test fun tickersAreReadInAnyCase() {
        val list = list(
            listOf(ExchangeBalance("okx", " eth ", 1.0, 2_000.0), ExchangeBalance("okx", "Eth", 2.0, 2_000.0)),
        )

        assertEquals(3.0, list.line("ethereum").heldQuantity, 0.0)
        assertEquals("ETH", list.line("ethereum").ticker)
    }

    /** What the matcher gives that cannot be a coin's id is not taken for one. */
    @Test fun anIdThatIsNoCoinIdIsNoCoin() {
        val list = AssetList.of(recorded, listOf(ExchangeBalance("okx", "ODD", 1.0, 2.0)), { "Not An Id" }, ranks)

        assertNull(list.line("exchange:ODD").coin)
        assertEquals(2.0, list.line("exchange:ODD").value!!, 0.0)
    }
}
