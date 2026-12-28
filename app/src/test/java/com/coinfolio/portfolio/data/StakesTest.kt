package com.coinfolio.portfolio.data

import android.content.Context
import com.coinfolio.portfolio.data.Exchanges.Balance
import com.coinfolio.portfolio.data.Exchanges.Snapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The positions of a portfolio's exchanges and their sums. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class StakesTest {
    private val context = RuntimeEnvironment.getApplication()

    @After fun forget() {
        for (name in listOf("coinfolio_exchange_keys_v1", "coinfolio_exchanges_v1")) {
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun position(asset: String, amount: Double, terms: EarnTerms, brought: Double = 0.0) =
        EarnPosition(asset, amount, EarnKind.LOCKED, terms, reward(asset, brought))

    private fun position(asset: String, amount: Double, rate: Double? = null) =
        position(asset, amount, EarnTerms(rate = rate.asRate()))

    private fun place(vararg positions: EarnPosition) =
        StakePlace(Exchanges.OKX, listOf(EarnReading("savings", 1, positions.toList())), PRICES)

    private fun keep(exchange: String, book: String?, vararg readings: EarnReading) {
        context.getSharedPreferences("coinfolio_exchange_keys_v1", Context.MODE_PRIVATE).edit()
            .putString(exchange, "sealed").commit()
        Exchanges.setBook(context, exchange, book)
        val balances = PRICES.map { (asset, price) -> Balance(asset, 1.0, price) } + Balance("XYZ", 1.0, null)
        Exchanges.keep(context, Snapshot(exchange, 5, balances, readings.toList()))
    }

    @Test fun theAverageRateIsByTheValueOfEachPosition() {
        // $3000 at 10 % and $1000 at 2 %: $320 a year of $4000. The third has no rate, the fourth no price.
        val sums = StakeSums(
            listOf(
                place(position("ETH", 1.0, 0.10), position("USDT", 500.0)),
                place(position("USDT", 1000.0, 0.02), position("XYZ", 7.0, 0.5)),
            ),
            0,
        )
        assertEquals(4, sums.count)
        assertEquals(4500.0, sums.value, 1e-9)
        assertEquals(320.0, sums.yearly!!, 1e-9)
        assertEquals(0.08, sums.rate!!, 1e-12)
    }

    @Test fun whatIsNotToldIsNotCounted() {
        val sums = StakeSums(listOf(place(position("ETH", 1.0))), 0)
        assertEquals(listOf(null, null, null, null), listOf(sums.rate, sums.yearly, sums.rewarded, sums.next))
        val none = StakeSums(emptyList(), 0)
        assertEquals(0 to 0.0, none.count to none.value)
    }

    @Test fun rewardsAreAtTodaysPriceAndTheNextDayIsYetToCome() {
        val sums = StakeSums(
            listOf(
                place(
                    position("ETH", 1.0, EarnTerms(until = 50), 0.01),
                    position("USDT", 1.0, EarnTerms(until = 200, renews = false), 2.0),
                    position("XYZ", 1.0, EarnTerms(until = 150), 5.0),
                    // Put in again on its day: these coins do not come back.
                    position("USDT", 1.0, EarnTerms(until = 120, renews = true)),
                ),
            ),
            100,
        )
        assertEquals(32.0, sums.rewarded!!, 1e-9)
        assertEquals(listOf("XYZ"), sums.unpriced)
        assertEquals(150L, sums.next)
    }

    @Test fun aPortfolioHasTheExchangesCountedInIt() {
        val held = listOf(position("USDT", 10.0), position("ETH", 1.0), position("XYZ", 9.0))
        keep(Exchanges.OKX, null, EarnReading("savings", 3, held))
        keep(Exchanges.KRAKEN, "b1", EarnReading("earn", 3, listOf(position("ETH", 1.0)), adds = false))
        // Nothing earns here, but one product could not be read.
        keep(Exchanges.BYBIT, null, EarnReading("OnChain", 0, emptyList(), "10005"))
        keep(Exchanges.BINANCE, null, EarnReading("flexible", 3, emptyList()))

        val main = Stakes.of(context, null)

        assertEquals(listOf(Exchanges.OKX, Exchanges.BYBIT), main.map { it.exchange })
        assertEquals(listOf("ETH", "USDT", "XYZ"), main[0].stakes.map { it.position.asset })
        assertEquals(listOf(3000.0, 10.0, null), main[0].stakes.map { it.value })
        assertEquals(1, Stakes.elsewhere(context, null))
        assertEquals(listOf(Exchanges.KRAKEN), Stakes.of(context, "b1").map { it.exchange })
        assertEquals(3, Stakes.elsewhere(context, "b1"))
        assertNull(Stakes.of(context, null)[1].stakes.firstOrNull())
    }

    private companion object {
        val PRICES = mapOf("ETH" to 3000.0, "USDT" to 1.0)
    }
}
