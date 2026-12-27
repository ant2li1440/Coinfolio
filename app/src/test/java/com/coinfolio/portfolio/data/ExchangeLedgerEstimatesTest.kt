package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.imports.Leg
import com.coinfolio.portfolio.domain.Portfolio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What trades do not tell — coins that came or went without one — as the estimates the records are made whole with,
 * pinned figure by figure ([ExchangeLedgerStories]).
 */
class ExchangeLedgerEstimatesTest : ExchangeLedgerStories() {
    @Test fun coinsThatWereThereBeforeTheFirstReadingAreBoughtThatDayAtItsPrice() {
        val seen = listOf(saw(at("2024-03-01"), "BTC 2 at 50000", "PEPE 9"))
        val records = ledger.of(history(emptyList(), seen), emptyMap())

        assertEquals(listOf("2024-03-01 bought 2 bitcoin for 100000.00 ~"), said(records))
        assertEquals("An asset the app knows no coin for stays known by its balance", setOf("BTC"), records.covered)
    }

    @Test fun coinsSoldThatWereNotSeenToComeAreBoughtOnTheDayOfTheSaleAtItsPrice() {
        val records = ledger.of(
            history(
                listOf(sell("ETH-USDT", at("2024-02-01"), 1.0, 3_000.0)),
                listOf(saw(at("2024-03-01"), "ETH 0.5 at 3500", "USDT 3000 at 1")),
            ),
            emptyMap(),
        )

        assertEquals(
            listOf(
                "2024-02-01 bought 1 ethereum for 3000.00 ~",
                "2024-02-01 bought 3000 tether for 3000.00",
                "2024-02-01 sold 1 ethereum for 3000.00 (Binance)",
                "2024-03-01 bought 0.5 ethereum for 1750.00 ~",
            ),
            said(records),
        )
        assertEquals(
            listOf("ethereum 0.5 cost 1750.00 taken 0.00", "tether 3000 cost 3000.00 taken 0.00"),
            sums(records),
        )
    }

    @Test fun coinsThatLeftWithoutATradeAreSoldThatDayAtItsPrice() {
        val records = ledger.of(
            history(emptyList(), listOf(
                saw(at("2024-03-01"), "BTC 1 at 50000"),
                saw(at("2024-03-09"), "BTC 0.4 at 60000")),
            ),
            emptyMap(),
        )

        assertEquals(
            listOf(
                "2024-03-01 bought 1 bitcoin for 50000.00 ~",
                "2024-03-09 sold 0.6 bitcoin for 36000.00 (Ушло с Binance) ~",
            ),
            said(records),
        )
        assertEquals(listOf("bitcoin 0.4 cost 20000.00 taken 6000.00"), sums(records))
    }

    @Test fun aDifferenceWorthACentOrLessWaitsUntilItIsWorthMore() {
        val records = ledger.of(
            history(
                emptyList(),
                listOf(
                    saw(at("2024-03-01"), "BTC 1 at 60000"),
                    saw(at("2024-03-02"), "BTC 1.0000001 at 60000"),
                    saw(at("2024-03-03"), "BTC 1.0000002 at 60000"),
                ),
            ),
            emptyMap(),
        )

        assertEquals(
            listOf("2024-03-01 bought 1 bitcoin for 60000.00 ~", "2024-03-03 bought 0.0000002 bitcoin for 0.01 ~"),
            said(records),
        )
        assertEquals(listOf("bitcoin 1.0000002 cost 60000.01 taken 0.00"), sums(records))
    }

    /**
     * Five coins bought and five moved out between two readings: the balance is as it was, so the second reading
     * told no price of the coin, and the app knows none of that day.
     */
    private val unchanged = history(
        listOf(buy("SOL-USDT", at("2024-03-05"), 5.0, 150.0)),
        listOf(saw(at("2024-03-01"), "SOL 10 at 140", "USDT 1000 at 1"), saw(at("2024-03-06"), "USDT 250 at 1")),
    )

    @Test fun aDifferenceOnADayWithoutAPriceIsCountedAtTheLastPriceKnownOfTheCoin() {
        val records = ledger.of(unchanged, emptyMap())

        assertEquals(
            listOf(
                "2024-03-01 bought 10 solana for 1400.00 ~",
                "2024-03-01 bought 1000 tether for 1000.00 ~",
                "2024-03-05 bought 5 solana for 750.00",
                "2024-03-05 sold 750 tether for 750.00 (Binance)",
                "2024-03-06 sold 5 solana for 750.00 (Ушло с Binance) ~",
            ),
            said(records),
        )
        assertEquals(listOf("solana 10 cost 1433.33 taken 33.33", "tether 250 cost 250.00 taken 0.00"), sums(records))
        assertEquals("The price to find", setOf<Pair<Leg, String>>(sol to "2024-03-06"), records.unpriced)
        assertEquals(setOf("SOL", "USDT"), records.covered)
    }

    @Test fun andAtThePriceOfTheDayOnceItIsFound() {
        prices[sol to "2024-03-06"] = 152.0

        val records = ledger.of(unchanged, emptyMap())

        assertEquals("2024-03-06 sold 5 solana for 760.00 (Ушло с Binance) ~", said(records).last())
        assertEquals(emptySet<Pair<Leg, String>>(), records.unpriced)
    }

    /** A coin the exchange told no price of, on a day the app knows none of either. */
    private val unknown = listOf(saw(at("2024-03-01"), "SOL 10", "USDT 1000 at 1"))

    @Test fun aCoinNoPriceIsKnownOfHasNoRecords() {
        val records = ledger.of(history(emptyList(), unknown, seenAt = at("2024-03-07")), emptyMap())

        assertEquals(listOf("2024-03-01 bought 1000 tether for 1000.00 ~"), said(records))
        assertEquals(setOf("USDT"), records.covered)
        assertEquals(setOf<Pair<Leg, String>>(sol to "2024-03-01", sol to "2024-03-07"), records.unpriced)
    }

    @Test fun untilTheLastReadingOfBalancesTellsItsPrice() {
        val records = ledger.of(history(emptyList(), unknown, seenAt = at("2024-03-07")), mapOf("SOL" to 160.0))

        assertEquals(
            listOf("2024-03-01 bought 1000 tether for 1000.00 ~", "2024-03-07 bought 10 solana for 1600.00 ~"),
            said(records),
        )
        assertEquals(setOf("SOL", "USDT"), records.covered)
    }

    @Test fun aCoinNoPriceWasKnownOfThatIsGoneIsSettled() {
        val records = ledger.of(history(emptyList(), unknown + saw(at("2024-03-06"), "SOL 0")), emptyMap())

        assertEquals(listOf("2024-03-01 bought 1000 tether for 1000.00 ~"), said(records))
        assertEquals(setOf("SOL", "USDT"), records.covered)
    }

    @Test fun theLastPriceKnownMayBeTheExchangesOwnAtAReading() {
        val seen = listOf(
            saw(at("2024-03-01"), "SOL 10 at 140"),
            // Too small a change to record, but the exchange told its price.
            saw(at("2024-03-02"), "SOL 10.00000001 at 200"),
            saw(at("2024-03-03"), "SOL 15"),
        )

        val records = ledger.of(history(emptyList(), seen), emptyMap())

        assertEquals("2024-03-03 bought 5 solana for 1000.00 ~", said(records).last())
    }

    @Test fun orTheDollarPriceOfAPurchasePaidInACurrency() {
        prices[eur to "2024-03-05"] = 1.1
        val trades = listOf(buy("BTC-EUR", at("2024-03-05"), 0.01, 55_000.0))

        val records = ledger.of(history(trades, listOf(saw(at("2024-03-06"), "BTC 0.02"))), emptyMap())

        assertEquals("2024-03-06 bought 0.01 bitcoin for 605.00 ~", said(records).last())
    }

    @Test fun orThePriceOfASale() {
        val trades = listOf(sell("SOL-USDT", at("2024-03-05"), 4.0, 150.0))
        val seen = listOf(saw(at("2024-03-01"), "SOL 10 at 140"), saw(at("2024-03-06"), "USDT 600 at 1"))

        val records = ledger.of(history(trades, seen), emptyMap())

        // The exchange still holds ten: the four sold came back, on a day without a price.
        assertEquals("2024-03-06 bought 4 solana for 600.00 ~", said(records).last())
    }

    @Test fun aDayPriceOfNothingIsNoPrice() {
        prices[sol to "2024-03-01"] = 0.0

        val records = ledger.of(history(emptyList(), unknown), emptyMap())

        assertEquals(setOf("USDT"), records.covered)
        assertEquals(setOf<Pair<Leg, String>>(sol to "2024-03-01"), records.unpriced)
    }

    @Test fun orASaleOfTheCoinDoes() {
        val trades = listOf(sell("SOL-USDT", at("2024-03-05"), 4.0, 150.0))

        val records = ledger.of(history(trades, unknown + saw(at("2024-03-06"), "USDT 1600 at 1")), emptyMap())

        // The four coins sold are estimated at the sale's price; the ten still there, at it too, at the next reading.
        assertEquals(
            listOf(
                "2024-03-01 bought 1000 tether for 1000.00 ~",
                "2024-03-05 bought 4 solana for 600.00 ~",
                "2024-03-05 bought 600 tether for 600.00",
                "2024-03-05 sold 4 solana for 600.00 (Binance)",
                "2024-03-06 bought 10 solana for 1500.00 ~",
            ),
            said(records),
        )
        assertEquals(setOf<Pair<Leg, String>>(sol to "2024-03-01", sol to "2024-03-06"), records.unpriced)
    }

    @Test fun anEstimateTheAppsRulesRefuseLeavesItsCoinWithoutRecords() {
        val tomorrow = System.currentTimeMillis() + 2 * 24 * 3_600_000L
        val records = ledger.of(
            history(emptyList(), listOf(saw(at("2024-03-01"), "ETH 1 at 3000"), saw(tomorrow, "BTC 1 at 60000"))),
            emptyMap(),
        )

        assertEquals(listOf("2024-03-01 bought 1 ethereum for 3000.00 ~"), said(records))
        assertEquals(setOf("ETH"), records.covered)
    }

    @Test fun aPriceTheExchangeToldAsNothingIsLookedUpForTheDay() {
        prices[btc to "2024-03-01"] = 50_000.0

        val records = ledger.of(history(emptyList(), listOf(saw(at("2024-03-01"), "BTC 1 at 0"))), emptyMap())

        assertEquals(listOf("2024-03-01 bought 1 bitcoin for 50000.00 ~"), said(records))
    }

    @Test fun anEstimateKeepsItsIdAsMoreHistoryIsRead() {
        val sold = sell("ETH-USDT", at("2024-02-01"), 1.0, 3_000.0)
        val first = saw(at("2024-03-01"), "ETH 0.5 at 3500", "USDT 3000 at 1")
        val once = ledger.of(history(listOf(sold), listOf(first)), emptyMap())
        val more = listOf(
            sell("ETH-USDT", at("2024-01-15"), 2.0, 2_500.0),
            sold,
            buy("BTC-USDT", at("2024-03-05"), 0.01, 60_000.0),
        )
        val seen = listOf(first, saw(at("2024-03-06"), "BTC 0.01 at 61000", "USDT 2400 at 1"))
        val later = ledger.of(history(more, seen), emptyMap())

        // Once: the coin sold on 1 February, and the half coin seen on 1 March.
        assertEquals(2, once.estimated.size)
        assertTrue("${once.estimated} in ${later.estimated}", later.estimated.containsAll(once.estimated))
        // Later also: the two coins sold in January, and the 5000 dollars they brought that were gone by March.
        assertEquals(4, later.estimated.size)
    }

    @Test fun twoSalesAtOneMomentHaveEstimatesOfTheirOwn() {
        val records = ledger.of(
            history(
                listOf(
                    sell("ETH-USDT", at("2024-02-01"), 1.0, 3_000.0),
                    sell("ETH-USDC", at("2024-02-01"), 2.0, 3_001.0),
                ),
                listOf(saw(at("2024-03-01"), "USDT 3000 at 1", "USDC 6002 at 1")),
            ),
            emptyMap(),
        )

        assertEquals(
            listOf(
                "2024-02-01 bought 1 ethereum for 3000.00 ~",
                "2024-02-01 bought 2 ethereum for 6002.00 ~",
                "2024-02-01 bought 3000 tether for 3000.00",
                "2024-02-01 bought 6002 usd-coin for 6002.00",
                "2024-02-01 sold 1 ethereum for 3000.00 (Binance)",
                "2024-02-01 sold 2 ethereum for 6002.00 (Binance)",
            ),
            said(records),
        )
    }

    /** The app's own sum of a coin's records: never below nothing, and what is left of it. */
    private fun left(records: ExchangeRecords, coin: String): Double {
        val holding = Portfolio.holdings(records.purchases, records.operations).single { it.coin == coin }
        assertTrue("$coin is never below nothing", holding.balanceValid)
        return holding.quantity
    }

    @Test fun coinsEstimatedForASaleAreNeverFewerThanItNeeds() {
        // 0.1 + 0.2 is a hair more than 0.3 in a phone's arithmetic; what is short of it rounds to 0.3 exactly.
        val trades = listOf(
            buy("BTC-USDT", at("2024-03-02"), 3e-17, 60_000.0),
            sell("BTC-USDT", at("2024-03-04"), 0.1 + 0.2, 60_000.0),
        )

        val records = ledger.of(history(trades, listOf(saw(at("2024-03-05"), "USDT 18000 at 1"))), emptyMap())

        assertTrue(left(records, "bitcoin") < 1e-15)
        assertEquals("What is left is worth no looking up of a price", emptySet<Pair<Leg, String>>(), records.unpriced)
    }

    @Test fun coinsEstimatedAsGoneAreNeverMoreThanThereWere() {
        prices[btc to "2024-03-05"] = 60_000.0
        val trades = listOf(
            buy("BTC-USDT", at("2024-03-02"), 0.3, 60_000.0),
            buy("BTC-USDT", at("2024-03-03"), 3e-17, 60_000.0),
        )
        val seen = listOf(saw(at("2024-03-04"), "BTC 0.3 at 60000"), saw(at("2024-03-05"), "BTC 0"))

        val records = ledger.of(history(trades, seen), emptyMap())

        assertTrue(left(records, "bitcoin") < 1e-15)
        assertEquals("2024-03-05 sold 0.3 bitcoin for 18000.00 (Ушло с Binance) ~", said(records).last())
    }
}
