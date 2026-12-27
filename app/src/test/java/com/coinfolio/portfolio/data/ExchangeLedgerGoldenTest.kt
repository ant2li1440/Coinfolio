package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.imports.Leg
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The trades an exchange told, as the records they come to, pinned figure by figure ([ExchangeLedgerStories]). */
class ExchangeLedgerGoldenTest : ExchangeLedgerStories() {
    @Test fun moneyPutInAndACoinBoughtWithIt() {
        prices[btc to "2024-03-05"] = 59_000.0
        val records = ledger.of(
            history(
                listOf(buy("BTC-USDT", at("2024-03-05"), 0.01, 60_000.0, TradeFee(0.00001, "BTC"))),
                listOf(
                    saw(at("2024-03-01"), "USDT 1000 at 0.9993"),
                    saw(at("2024-03-06"), "BTC 0.00999 at 61000", "USDT 400 at 1"),
                ),
            ),
            emptyMap(),
        )

        assertEquals(
            listOf(
                "2024-03-01 bought 1000 tether for 1000.00 ~",
                "2024-03-05 bought 0.00999 bitcoin for 600.00",
                "2024-03-05 sold 600 tether for 600.00 (Binance)",
            ),
            said(records),
        )
        assertEquals(
            listOf("bitcoin 0.00999 cost 600.00 taken 0.00", "tether 400 cost 400.00 taken 0.00"),
            sums(records),
        )
        assertEquals(setOf("USDT", "BTC"), records.covered)
        assertEquals(emptySet<Pair<Leg, String>>(), records.unpriced)
    }

    @Test fun theCoinSoldAtAProfit() {
        val records = ledger.of(
            history(
                listOf(
                    buy("BTC-USDT", at("2024-03-05"), 0.01, 60_000.0, TradeFee(0.00001, "BTC")),
                    sell("BTC-USDT", at("2024-03-10"), 0.00999, 70_000.0, TradeFee(0.6993, "USDT")),
                ),
                listOf(
                    saw(at("2024-03-01"), "USDT 1000 at 1"),
                    saw(at("2024-03-06"), "BTC 0.00999 at 61000", "USDT 400 at 1"),
                    saw(at("2024-03-11"), "BTC 0", "USDT 1098.6007 at 1"),
                ),
            ),
            emptyMap(),
        )

        assertEquals(
            listOf(
                "2024-03-01 bought 1000 tether for 1000.00 ~",
                "2024-03-05 bought 0.00999 bitcoin for 600.00",
                "2024-03-05 sold 600 tether for 600.00 (Binance)",
                "2024-03-10 bought 698.6007 tether for 698.60",
                "2024-03-10 sold 0.00999 bitcoin for 698.60 (Binance)",
            ),
            said(records),
        )
        assertEquals(
            listOf("bitcoin 0 cost 0.00 taken 98.60", "tether 1098.6007 cost 1098.60 taken 0.00"),
            sums(records),
        )
    }

    @Test fun aFeeInAThirdCoinIsASaleOfThatCoin() {
        prices[bnb to "2024-03-05"] = 400.0
        val records = ledger.of(
            history(
                listOf(buy("ETH-USDT", at("2024-03-05"), 1.0, 3_000.0, TradeFee(0.01, "BNB"))),
                listOf(
                    saw(at("2024-03-01"), "USDT 5000 at 1", "BNB 1 at 390"),
                    saw(at("2024-03-06"), "ETH 1 at 3100", "USDT 2000 at 1", "BNB 0.99 at 395"),
                ),
            ),
            emptyMap(),
        )

        assertEquals(
            listOf(
                "2024-03-01 bought 1 binancecoin for 390.00 ~",
                "2024-03-01 bought 5000 tether for 5000.00 ~",
                "2024-03-05 bought 1 ethereum for 3004.00",
                "2024-03-05 sold 0.01 binancecoin for 4.00 (Binance)",
                "2024-03-05 sold 3000 tether for 3000.00 (Binance)",
            ),
            said(records),
        )
        assertEquals(
            listOf("binancecoin 0.99 cost 386.10 taken 0.10", "ethereum 1 cost 3004.00 taken 0.00",
                "tether 2000 cost 2000.00 taken 0.00"),
            sums(records),
        )
    }

    private val swap = history(
        listOf(buy("ETH-BTC", at("2024-03-05"), 2.0, 0.05)),
        listOf(saw(at("2024-03-01"), "BTC 1 at 60000"), saw(at("2024-03-06"), "BTC 0.9 at 65000", "ETH 2 at 3300")),
    )

    @Test fun aCoinBoughtForAnotherIsASwapAtThePriceOfTheDay() {
        prices[btc to "2024-03-05"] = 64_000.0

        val records = ledger.of(swap, emptyMap())

        assertEquals(
            listOf(
                "2024-03-01 bought 1 bitcoin for 60000.00 ~",
                "2024-03-05 bought 2 ethereum for 6400.00",
                "2024-03-05 sold 0.1 bitcoin for 6400.00 (на ETH)",
            ),
            said(records),
        )
        assertEquals(
            listOf("bitcoin 0.9 cost 54000.00 taken 400.00", "ethereum 2 cost 6400.00 taken 0.00"),
            sums(records),
        )
    }

    @Test fun aTradeWhosePriceIsNotKnownYetShowsAsWhatCameAndWent() {
        val records = ledger.of(swap, emptyMap())

        assertEquals(
            listOf(
                "2024-03-01 bought 1 bitcoin for 60000.00 ~",
                "2024-03-06 bought 2 ethereum for 6600.00 ~",
                "2024-03-06 sold 0.1 bitcoin for 6500.00 (Ушло с Binance) ~",
            ),
            said(records),
        )
        assertEquals("The price to find", setOf<Pair<Leg, String>>(eth to "2024-03-05"), records.unpriced)
        assertEquals(setOf("BTC", "ETH"), records.covered)
    }

    @Test fun aTradeReadLaterTakesThePlaceOfTheEstimate() {
        val seen = listOf(
            saw(at("2024-03-01"), "USDT 1000 at 1"),
            saw(at("2024-03-06"), "SOL 4 at 160", "USDT 400 at 1"),
        )
        val before = ledger.of(history(emptyList(), seen), emptyMap())
        val after = ledger.of(history(listOf(buy("SOL-USDT", at("2024-03-05"), 4.0, 150.0)), seen), emptyMap())

        assertEquals(
            listOf(
                "2024-03-01 bought 1000 tether for 1000.00 ~",
                "2024-03-06 bought 4 solana for 640.00 ~",
                "2024-03-06 sold 600 tether for 600.00 (Ушло с Binance) ~",
            ),
            said(before),
        )
        assertEquals(
            listOf(
                "2024-03-01 bought 1000 tether for 1000.00 ~",
                "2024-03-05 bought 4 solana for 600.00",
                "2024-03-05 sold 600 tether for 600.00 (Binance)",
            ),
            said(after),
        )
    }

    @Test fun aCoinBoughtForACurrencyIsCountedAtItsRateOfTheDay() {
        prices[eur to "2024-03-05"] = 1.1
        val records = ledger.of(
            history(
                listOf(buy("BTC-EUR", at("2024-03-05"), 0.01, 55_000.0, TradeFee(0.00001, "BTC"))),
                listOf(
                    saw(at("2024-03-01"), "EUR 1000 at 1.08"),
                    saw(at("2024-03-06"), "BTC 0.00999 at 61000", "EUR 450 at 1.08"),
                ),
            ),
            emptyMap(),
        )

        assertEquals(listOf("2024-03-05 bought 0.00999 bitcoin for 605.00 paid 550.00 EUR"), said(records))
        assertEquals("A currency is known by its balance alone", setOf("BTC"), records.covered)
    }

    @Test fun oneDollarCoinForAnotherMovesBoth() {
        val records = ledger.of(
            history(
                listOf(buy("USDC-USDT", at("2024-03-05"), 500.0, 0.9998, TradeFee(0.5, "USDC"))),
                listOf(
                    saw(at("2024-03-01"), "USDT 1000 at 1"),
                    saw(at("2024-03-06"), "USDC 499.5 at 1", "USDT 500.1 at 1"),
                ),
            ),
            emptyMap(),
        )

        assertEquals(
            listOf(
                "2024-03-01 bought 1000 tether for 1000.00 ~",
                "2024-03-05 bought 499.5 usd-coin for 499.50",
                "2024-03-05 sold 499.9 tether for 499.90 (Binance)",
            ),
            said(records),
        )
        assertEquals(
            listOf("tether 500.1 cost 500.10 taken 0.00", "usd-coin 499.5 cost 499.50 taken 0.00"),
            sums(records),
        )
    }

    @Test fun balancesAreExactThroughManyTrades() {
        val trades = listOf(
            buy("BTC-USDT", at("2024-03-02"), 0.1, 60_000.0),
            buy("BTC-USDT", at("2024-03-03"), 0.2, 60_000.0),
            sell("BTC-USDT", at("2024-03-04"), 0.3, 60_000.0),
        )
        val records = ledger.of(
            history(trades, listOf(
                saw(at("2024-03-01"), "USDT 100000 at 1"),
                saw(at("2024-03-05"), "USDT 100000 at 1")),
            ),
            emptyMap(),
        )

        assertEquals(listOf("bitcoin 0 cost 0.00 taken 0.00", "tether 100000 cost 100000.00 taken 0.00"), sums(records))
        assertEquals("No estimate but the money put in", 1, records.estimated.size)
    }

    @Test fun aTradeAfterTheLastReadingOfBalancesIsRecorded() {
        val records = ledger.of(
            history(
                listOf(buy("BTC-USDT", at("2024-03-05"), 0.01, 60_000.0)),
                listOf(saw(at("2024-03-01"), "USDT 1000 at 1")),
            ),
            emptyMap(),
        )

        assertEquals(listOf("bitcoin 0.01 cost 600.00 taken 0.00", "tether 400 cost 400.00 taken 0.00"), sums(records))
        assertEquals(setOf("USDT", "BTC"), records.covered)
    }

    @Test fun anExchangeSeenEmptyHasSoldWhatItsTradesLeft() {
        prices[btc to "2024-03-09"] = 70_000.0
        val bought = listOf(buy("BTC-EUR", at("2024-03-05"), 0.01, 55_000.0))
        val empty = ExchangeHistory(bought, TradeReading(), emptyList(), at("2024-03-09"))

        val waiting = ledger.of(empty, emptyMap())

        // The currency's rate is not known: the purchase waits for it.
        assertEquals(setOf<Pair<Leg, String>>(eur to "2024-03-05"), waiting.unpriced)
        assertEquals(emptyList<String>(), said(waiting))

        prices[eur to "2024-03-05"] = 1.1
        assertEquals(
            listOf(
                "2024-03-05 bought 0.01 bitcoin for 605.00 paid 550.00 EUR",
                "2024-03-09 sold 0.01 bitcoin for 700.00 (Ушло с Binance) ~",
            ),
            said(ledger.of(empty, emptyMap())),
        )
    }

    @Test fun aTradeTheAppsRulesRefuseIsLeftOutWhole() {
        val tomorrow = System.currentTimeMillis() + 2 * 24 * 3_600_000L
        val records = ledger.of(
            history(listOf(buy("BTC-USDT", tomorrow, 0.01, 60_000.0)), listOf(saw(at("2024-03-01"), "USDT 1000 at 1"))),
            emptyMap(),
        )

        assertEquals(listOf("2024-03-01 bought 1000 tether for 1000.00 ~"), said(records))
    }

    @Test fun aTradeInAnAssetTheAppKnowsNoCoinForIsLeftOutAndItsMoneyShowsAsGone() {
        val records = ledger.of(
            history(
                listOf(buy("PEPE-USDT", at("2024-03-05"), 1_000_000.0, 0.00001)),
                listOf(saw(at("2024-03-01"), "USDT 1000 at 1"), saw(at("2024-03-06"), "PEPE 1000000", "USDT 990 at 1")),
            ),
            emptyMap(),
        )

        assertEquals(
            listOf(
                "2024-03-01 bought 1000 tether for 1000.00 ~",
                "2024-03-06 sold 10 tether for 10.00 (Ушло с Binance) ~",
            ),
            said(records),
        )
        assertEquals(setOf("USDT"), records.covered)
    }

    @Test fun aFeeInAnAssetTheAppKnowsNoCoinForIsNotCounted() {
        val records = ledger.of(
            history(
                listOf(buy("BTC-USDT", at("2024-03-05"), 0.01, 60_000.0, TradeFee(5.0, "PEPE"))),
                listOf(saw(at("2024-03-01"), "USDT 1000 at 1")),
            ),
            emptyMap(),
        )

        assertEquals(
            listOf(
                "2024-03-01 bought 1000 tether for 1000.00 ~",
                "2024-03-05 bought 0.01 bitcoin for 600.00",
                "2024-03-05 sold 600 tether for 600.00 (Binance)",
            ),
            said(records),
        )
    }

    @Test fun aFeeInTheMoneyPaidIsPaidOnTop() {
        val records = ledger.of(
            history(
                listOf(buy("BTC-USDT", at("2024-03-05"), 0.01, 60_000.0, TradeFee(0.6, "USDT"))),
                listOf(saw(at("2024-03-01"), "USDT 1000 at 1")),
            ),
            emptyMap(),
        )

        assertEquals(
            listOf("bitcoin 0.01 cost 600.60 taken 0.00", "tether 399.4 cost 399.40 taken 0.00"),
            sums(records),
        )
    }

    @Test fun aCoinSoldForACurrencyBringsItsWorthAtTheRateOfTheDay() {
        prices[eur to "2024-03-10"] = 1.1
        val records = ledger.of(
            history(
                listOf(sell("BTC-EUR", at("2024-03-10"), 0.5, 50_000.0, TradeFee(25.0, "EUR"))),
                listOf(saw(at("2024-03-01"), "BTC 1 at 60000")),
            ),
            emptyMap(),
        )

        assertEquals(
            listOf(
                "2024-03-01 bought 1 bitcoin for 60000.00 ~",
                "2024-03-10 sold 0.5 bitcoin for 27472.50 (Binance)",
            ),
            said(records),
        )
        assertEquals(listOf("bitcoin 0.5 cost 30000.00 taken -2527.50"), sums(records))
    }

    @Test fun dollarCoinsBoughtForACurrencyAreBoughtAtOneDollar() {
        val records = ledger.of(
            history(
                listOf(buy("USDT-EUR", at("2024-03-05"), 1_000.0, 0.92)),
                listOf(saw(at("2024-03-06"), "USDT 1000 at 1")),
            ),
            emptyMap(),
        )

        assertEquals(listOf("2024-03-05 bought 1000 tether for 1000.00"), said(records))
        assertEquals(emptySet<String>(), records.estimated)
        assertEquals(emptySet<Pair<Leg, String>>(), records.unpriced)
    }

    @Test fun tradesKeptNewestFirstGiveTheSameRecords() {
        val trades = listOf(
            buy("BTC-USDT", at("2024-03-05"), 0.01, 60_000.0, TradeFee(0.00001, "BTC")),
            sell("BTC-USDT", at("2024-03-10"), 0.00999, 70_000.0, TradeFee(0.6993, "USDT")),
        )
        val seen = listOf(saw(at("2024-03-01"), "USDT 1000 at 1"), saw(at("2024-03-11"), "USDT 1098.6007 at 1"))

        val records = ledger.of(history(trades.reversed(), seen), emptyMap())

        assertEquals(said(ledger.of(history(trades, seen), emptyMap())), said(records))
        assertEquals("No estimate but the money put in", 1, records.estimated.size)
    }

    @Test fun aTradeAtTheMomentOfAReadingIsCountedBeforeIt() {
        val records = ledger.of(
            history(
                listOf(buy("BTC-USDT", at("2024-03-05"), 0.01, 60_000.0)),
                listOf(
                    saw(at("2024-03-01"), "USDT 1000 at 1"),
                    saw(at("2024-03-05"), "BTC 0.01 at 60000", "USDT 400 at 1"),
                ),
            ),
            emptyMap(),
        )

        assertEquals("No estimate but the money put in", 1, records.estimated.size)
        assertEquals(listOf("bitcoin 0.01 cost 600.00 taken 0.00", "tether 400 cost 400.00 taken 0.00"), sums(records))
    }

    @Test fun oneDollarCoinSoldForAnotherMovesBothTheOtherWay() {
        val records = ledger.of(
            history(
                listOf(sell("USDC-USDT", at("2024-03-05"), 500.0, 1.0002, TradeFee(0.1, "DAI"))),
                listOf(saw(at("2024-03-01"), "USDC 1000 at 1", "DAI 5 at 1")),
            ),
            emptyMap(),
        )

        assertEquals(
            listOf(
                "2024-03-01 bought 1000 usd-coin for 1000.00 ~",
                "2024-03-01 bought 5 dai for 5.00 ~",
                "2024-03-05 bought 500.1 tether for 500.10",
                "2024-03-05 sold 0.1 dai for 0.10 (Binance)",
                "2024-03-05 sold 500 usd-coin for 500.00 (Binance)",
            ),
            said(records),
        )
    }

    @Test fun aTradeWithOneRecordRefusedLeavesNoneOfItsRecords() {
        // More coins than the app's rules take for one purchase; the money paid for them would be a valid sale.
        val records = ledger.of(
            history(
                listOf(buy("BTC-USDT", at("2024-03-05"), 2e15, 1e-9)),
                listOf(saw(at("2024-03-01"), "USDT 3000000 at 1")),
            ),
            emptyMap(),
        )

        assertEquals(listOf("2024-03-01 bought 3000000 tether for 3000000.00 ~"), said(records))
    }

    @Test fun theSameHistoryGivesTheSameRecordsUnderIdsOfTheirOwn() {
        prices[bnb to "2024-03-05"] = 400.0
        val told = history(
            listOf(
                buy("ETH-USDT", at("2024-03-05"), 1.0, 3_000.0, TradeFee(0.01, "BNB")),
                sell("ETH-USDT", at("2024-03-05", 13), 2.0, 3_100.0),
            ),
            listOf(
                saw(at("2024-03-01"), "USDT 5000 at 1", "BNB 1 at 390"),
                saw(at("2024-03-06"), "USDT 8200 at 1", "BNB 0.5 at 395"),
            ),
        )

        val once = ledger.of(told, emptyMap())
        val twice = ledger.of(told, emptyMap())

        assertEquals(once.purchases.map { it.id }, twice.purchases.map { it.id })
        assertEquals(once.operations.map { it.id }, twice.operations.map { it.id })
        assertEquals(once.purchases.size, once.purchases.map { it.id }.toSet().size)
        assertEquals(once.operations.size, once.operations.map { it.id }.toSet().size)
        val ids = once.purchases.map { it.id } + once.operations.map { it.id }
        assertTrue(ids.toString(), ids.all { it.matches(Regex("[a-z]+_[0-9a-f]{32}")) })
        val other = ExchangeLedger("okx", coins::get, { leg, day -> prices[leg to day] }, ZoneOffset.UTC,
            ExchangeLedger.Notes("OKX", "Ушло с OKX")).of(told, emptyMap())
        assertTrue("Another exchange's records are its own", other.purchases.none { it.id in ids })
    }

    @Test fun daysAreCountedWhereTheUserIs() {
        val late = LocalDate.parse("2024-03-05").atTime(23, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        val tokyo = ExchangeLedger("binance", coins::get, { _, _ -> null }, java.time.ZoneId.of("Asia/Tokyo"),
            ExchangeLedger.Notes("Binance", "Ушло с Binance"))

        val records = tokyo.of(history(emptyList(), listOf(saw(late, "BTC 1 at 60000"))), emptyMap())

        assertEquals(listOf("2024-03-06 bought 1 bitcoin for 60000.00 ~"), said(records))
    }
}
