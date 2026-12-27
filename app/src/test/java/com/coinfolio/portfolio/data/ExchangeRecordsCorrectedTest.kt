package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.domain.Portfolio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * The estimates among an exchange's records as the user corrects them ([ExchangeRecords.with]): the same coins
 * under the same id, at the price and on the day the user says, and the app's sums of them to the cent
 * ([ExchangeLedgerStories]). The story: two bitcoin that were on the exchange when the app first saw it, half of
 * one sold there since.
 */
class ExchangeRecordsCorrectedTest : ExchangeLedgerStories() {
    private fun twoBitcoinAndASale() = ledger.of(
        history(
            listOf(sell("BTC-USDT", at("2024-03-05"), 0.5, 60_000.0)),
            listOf(
                saw(at("2024-03-01"), "BTC 2 at 50000"),
                saw(at("2024-03-09"), "BTC 1.5 at 61000", "USDT 30000 at 1"),
            ),
        ),
        emptyMap(),
    )

    private fun estimateOf(records: ExchangeRecords, coin: String = "bitcoin") =
        records.purchases.single { it.coin == coin && it.id in records.estimated }

    /** A bitcoin seen on the first of March, and 0.4 of it left eight days later: 0.6 went without a trade. */
    private fun bitcoinThatLeft() = seen("BTC 1 at 50000", "BTC 0.4 at 60000")

    /** What the exchange held on the first of March, and on the ninth. */
    private fun seen(first: String, then: String) =
        ledger.of(history(emptyList(), listOf(saw(at("2024-03-01"), first), saw(at("2024-03-09"), then))), emptyMap())

    private val aBitcoin = "2024-03-01 bought 1 bitcoin for 50000.00 ~"

    /** The sale of the 0.6 that left, for [money]. */
    private fun left(money: String) = "2024-03-09 sold 0.6 bitcoin for $money (Ушло с Binance)"

    @Test fun theStoryAsTheAppEstimatesIt() {
        val records = twoBitcoinAndASale()

        assertEquals(
            listOf(
                "2024-03-01 bought 2 bitcoin for 100000.00 ~",
                "2024-03-05 bought 30000 tether for 30000.00",
                "2024-03-05 sold 0.5 bitcoin for 30000.00 (Binance)",
            ),
            said(records),
        )
        assertEquals(
            listOf("bitcoin 1.5 cost 75000.00 taken 5000.00", "tether 30000 cost 30000.00 taken 0.00"),
            sums(records),
        )
        assertEquals(emptyMap<String, Estimate>(), records.corrected)
    }

    @Test fun aCorrectedEstimateIsBoughtWhenAndForWhatTheUserSays() {
        val records = twoBitcoinAndASale()
        val estimate = estimateOf(records)

        val corrected = records.with(mapOf(estimate.id to Correction(20_000.0, "2023-01-10")))

        assertEquals(
            listOf(
                "2023-01-10 bought 2 bitcoin for 40000.00",
                "2024-03-05 bought 30000 tether for 30000.00",
                "2024-03-05 sold 0.5 bitcoin for 30000.00 (Binance)",
            ),
            said(corrected),
        )
        assertEquals(
            listOf("bitcoin 1.5 cost 30000.00 taken 20000.00", "tether 30000 cost 30000.00 taken 0.00"),
            sums(corrected),
        )
        val bought = corrected.purchases.single { it.coin == "bitcoin" }
        assertEquals("The same record", estimate.id, bought.id)
        assertEquals(20_000.0, bought.price, 0.0)
        assertEquals("The same coins", estimate.quantity, bought.quantity, 0.0)
        assertEquals(mapOf(estimate.id to Estimate("2024-03-01", 50_000.0)), corrected.corrected)
        assertEquals("No estimate any more", emptySet<String>(), corrected.estimated)
        assertEquals(records.covered, corrected.covered)
        assertEquals(records.unpriced, corrected.unpriced)
    }

    @Test fun aCorrectionOfThePriceAloneLeavesTheDay() {
        val records = twoBitcoinAndASale()

        val corrected = records.with(mapOf(estimateOf(records).id to Correction(20_000.0)))

        assertEquals("2024-03-01 bought 2 bitcoin for 40000.00", said(corrected).first())
        assertEquals(mapOf(estimateOf(records).id to Estimate("2024-03-01", 50_000.0)), corrected.corrected)
    }

    @Test fun aDayAfterTheCoinsWereSeenIsNotTakenAndThePriceIs() {
        val records = twoBitcoinAndASale()

        // Two days after the sale that needed the coins: taken, it would sell what was not there yet.
        val corrected = records.with(mapOf(estimateOf(records).id to Correction(20_000.0, "2024-03-07")))

        assertEquals("2024-03-01 bought 2 bitcoin for 40000.00", said(corrected).first())
        assertEquals(
            listOf("bitcoin 1.5 cost 30000.00 taken 20000.00", "tether 30000 cost 30000.00 taken 0.00"),
            sums(corrected),
        )
    }

    @Test fun coinsGotForNothingCostNothing() {
        val records = twoBitcoinAndASale()

        val corrected = records.with(mapOf(estimateOf(records).id to Correction(0.0)))

        assertEquals("2024-03-01 bought 2 bitcoin for 0.00", said(corrected).first())
        assertEquals("bitcoin 1.5 cost 0.00 taken 30000.00", sums(corrected).first())
    }

    @Test fun coinsThatLeftAreSoldForWhatTheUserSaysOnTheDayTheyWereMissed() {
        val records = bitcoinThatLeft()
        assertEquals(listOf(aBitcoin, left("36000.00") + " ~"), said(records))
        val sale = records.operations.single()

        // The day of a correction is of coins that came: a sale's own stays.
        val corrected = records.with(mapOf(sale.id to Correction(55_000.0, "2024-01-01")))

        assertEquals(listOf(aBitcoin, left("33000.00")), said(corrected))
        assertEquals(listOf("bitcoin 0.4 cost 20000.00 taken 3000.00"), sums(corrected))
        val sold = corrected.operations.single()
        assertEquals(sale.id, sold.id)
        assertEquals(55_000.0, sold.price, 0.0)
        assertEquals("The same coins", sale.quantity, sold.quantity, 0.0)
        assertEquals(Portfolio.SALE, sold.type)
        assertEquals(mapOf(sale.id to Estimate("2024-03-09", 60_000.0)), corrected.corrected)
        assertEquals("The purchase is an estimate still", setOf(records.purchases.single().id), corrected.estimated)
    }

    @Test fun eachEstimateIsCorrectedByItself() {
        val records = bitcoinThatLeft()
        val bought = records.purchases.single()
        val sold = records.operations.single()

        val corrected = records.with(
            mapOf(bought.id to Correction(30_000.0, "2022-06-01"), sold.id to Correction(55_000.0)),
        )

        assertEquals(listOf("2022-06-01 bought 1 bitcoin for 30000.00", left("33000.00")), said(corrected))
        assertEquals(listOf("bitcoin 0.4 cost 12000.00 taken 15000.00"), sums(corrected))
        assertEquals(setOf(bought.id, sold.id), corrected.corrected.keys)
    }

    @Test fun thePurchasesStayOldestFirst() {
        val records = seen("BTC 1 at 50000", "BTC 1.5 at 60000")
        assertEquals(listOf("2024-03-01", "2024-03-09"), records.purchases.map { it.date })

        val corrected = records.with(mapOf(records.purchases.last().id to Correction(40_000.0, "2024-02-01")))

        assertEquals(listOf("2024-02-01", "2024-03-01"), corrected.purchases.map { it.date })
        assertEquals(listOf(0.5, 1.0), corrected.purchases.map { it.quantity })
        assertEquals(listOf("bitcoin 1.5 cost 70000.00 taken 0.00"), sums(corrected))
    }

    @Test fun aPriceStillToBeFoundForAnotherCoinStaysAskedFor() {
        // Three ether with no price told and none known of that day: no records of them yet, and the day is asked.
        val records = seen("BTC 1 at 50000", "ETH 3")
        assertEquals(setOf(eth to "2024-03-09"), records.unpriced)

        val corrected = records.with(mapOf(records.purchases.single().id to Correction(30_000.0)))

        assertEquals(listOf("2024-03-01 bought 1 bitcoin for 30000.00"), said(corrected))
        assertEquals(setOf(eth to "2024-03-09"), corrected.unpriced)
        assertEquals(setOf("BTC"), corrected.covered)
    }

    @Test fun aCorrectionOfWhatIsNoEstimateHereChangesNothing() {
        val records = twoBitcoinAndASale()
        val traded = records.purchases.single { it.coin == "tether" }
        val sale = records.operations.single()

        assertSame("None at all", records, records.with(emptyMap()))
        assertSame("A record of a trade", records, records.with(mapOf(traded.id to Correction(0.5))))
        assertSame("A sale made on the exchange", records, records.with(mapOf(sale.id to Correction(70_000.0))))
        assertSame("An estimate that is no more", records, records.with(mapOf("est_gone" to Correction(1.0))))
    }

    @Test fun aCorrectionTheAppsRulesRefuseLeavesTheEstimate() {
        val records = twoBitcoinAndASale()
        val id = estimateOf(records).id

        for (refused in listOf(
            Correction(-1.0), Correction(Double.NaN), Correction(Double.POSITIVE_INFINITY), Correction(2e15),
            Correction(20_000.0, "2023-02-30"), Correction(20_000.0, "10-01-2023"), Correction(20_000.0, ""),
        )) {
            assertSame("$refused", records, records.with(mapOf(id to refused)))
        }
        val left = bitcoinThatLeft()
        assertSame(left, left.with(mapOf(left.operations.single().id to Correction(-1.0))))
        assertSame(left, left.with(mapOf(left.operations.single().id to Correction(Double.NaN))))
    }

    @Test fun oneRefusedLeavesTheOthersCorrected() {
        val records = bitcoinThatLeft()
        val bought = records.purchases.single()
        val sold = records.operations.single()

        val corrected = records.with(mapOf(bought.id to Correction(-5.0), sold.id to Correction(55_000.0)))

        assertEquals(listOf(aBitcoin, left("33000.00")), said(corrected))
        assertEquals(setOf(sold.id), corrected.corrected.keys)
    }

    @Test fun aCorrectionSaysWhyItIsRefused() {
        val records = bitcoinThatLeft()

        val refused = IllegalArgumentException::class.java
        assertThrows(refused) { Correction(-1.0).of(records.purchases.single()) }
        assertThrows(refused) { Correction(1.0, "2023-02-30").of(records.purchases.single()) }
        assertThrows(refused) { Correction(-1.0).of(records.operations.single()) }
    }
}
