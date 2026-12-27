package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.imports.Leg
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * When what the exchanges add to portfolios is said to have changed: each time something new is kept or forgotten
 * of an exchange, or it is counted elsewhere, or a past price is found; and not when nothing came of an asking.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangeChangesTest : ExchangeBooksHeldStories() {
    private val binance = Exchanges.BINANCE

    /** How many changes [work] is said to make. */
    private fun changes(work: () -> Unit): Long {
        val before = ExchangeChanges.count.value
        work()
        return ExchangeChanges.count.value - before
    }

    @Test fun aReadingOfBalancesIsAChange() {
        connect(binance)

        assertEquals(1, changes { sees(binance, at("2024-03-05"), "BTC 0.5 at 60000") })
        // The same balances later: when they were last read is new, and prices of that reading may count.
        assertEquals(1, changes { sees(binance, at("2024-03-06"), "BTC 0.5 at 60000") })
    }

    @Test fun aReadingOfBalancesOfAnExchangeWithoutAKeyIsNone() {
        assertEquals(0, changes { sees(binance, at("2024-03-05"), "BTC 0.5 at 60000") })
    }

    @Test fun aReadingOfTradesIsAChangeAndAnExchangeLeftAloneIsNone() {
        connect(binance)

        assertEquals(1, changes { reads(binance, buy("BTC-USDT", at("2024-03-05"), 0.01, 60_000.0)) })
        // It has just caught up, and nothing changed since: the exchange is not asked.
        assertEquals(0, changes { reads(binance, buy("ETH-USDT", at("2024-03-06"), 1.0, 3_000.0)) })
    }

    @Test fun countingAnExchangeInAnotherPortfolioIsAChange() {
        assertEquals("Counted in a portfolio for the first time", 1, changes { connect(binance) })
        assertEquals(1, changes { Exchanges.setBook(context, binance, "second") })
        assertEquals("Where it is counted already", 0, changes { Exchanges.setBook(context, binance, "second") })
        assertEquals(1, changes { Exchanges.setBook(context, binance, null) })
        assertEquals("The main portfolio again", 0, changes { Exchanges.setBook(context, binance, null) })
    }

    @Test fun anExchangeAdoptedByThePortfolioIsAChangeOnce() {
        connect(binance)
        context.getSharedPreferences("coinfolio_exchanges_v1", 0).edit().remove("book/$binance").commit()

        assertEquals(1, changes { Exchanges.adopt(context, "second") })
        assertEquals(0, changes { Exchanges.adopt(context, "second") })
        assertEquals(0, changes { Exchanges.adopt(context, null) })
    }

    @Test fun aPortfolioDeletedUnderAnExchangeIsAChange() {
        connect(binance, "second")
        connect(Exchanges.OKX)

        assertEquals("Its portfolio is still there", 0, changes { Exchanges.keepBooks(context, listOf("second")) })
        assertEquals(1, changes { Exchanges.keepBooks(context, listOf("third")) })
        assertEquals("Nothing more to take away", 0, changes { Exchanges.keepBooks(context, listOf("third")) })
    }

    @Test fun disconnectingAnExchangeIsAChange() {
        connect(binance)
        sees(binance, at("2024-03-05"), "BTC 0.5 at 60000")

        assertEquals(1, changes { Exchanges.disconnect(context, binance) })
    }

    @Test fun aPriceFoundIsAChangeAndAPriceNotFoundIsNone() = runTest {
        val needed = setOf<Pair<Leg, String>>(eth to "2024-03-05")
        val before = ExchangeChanges.count.value

        ExchangeDayPrices.find(context, needed, Source())
        assertEquals("No source has it", before, ExchangeChanges.count.value)

        now += DayPriceBook.RETRY_MILLIS
        ExchangeDayPrices.find(context, needed, Source(mapOf((eth to "2024-03-05") to 3_000.0)))
        assertEquals(before + 1, ExchangeChanges.count.value)

        ExchangeDayPrices.find(context, needed, Source(mapOf((eth to "2024-03-05") to 3_000.0)))
        assertEquals("Known already", before + 1, ExchangeChanges.count.value)
    }
}
