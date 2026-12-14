package com.coinfolio.portfolio.data.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When an alert fires: a price at or past its threshold, a 24-hour move of at least its percent either way, a fall of
 * the portfolio of at least its percent from the highest value seen since it was set; once, then not again for a
 * day; never on what is not known.
 */
class AlertRulesTest {
    /**
     * A market with the [prices] of coins by "coin/currency", their [moves], the portfolio's [value], the coins [held]
     * and what other holdings are [worth] now.
     */
    private class Market(
        val prices: Map<String, Double> = emptyMap(),
        val moves: Map<String, Double> = emptyMap(),
        val value: Double? = null,
        val held: Map<String, Double>? = null,
        val worth: Map<Map<String, Double>, Double> = emptyMap(),
    ) : AlertMarket {
        override fun price(coin: String, currency: String) = prices["$coin/$currency"]

        override fun dayMove(coin: String) = moves[coin]

        override fun portfolio() = value

        override fun holdings() = held

        override fun valueOf(holdings: Map<String, Double>) = worth[holdings]
    }

    private fun alert(kind: AlertKind, threshold: Double, coin: String? = "bitcoin", currency: String = "USD") =
        PriceAlert("1", kind, coin, threshold, currency, CREATED)

    private fun btc(price: Double, currency: String = "USD") = Market(prices = mapOf("bitcoin/$currency" to price))

    @Test fun aPriceAlertAboveFiresAtItsThresholdAndAboveIt() {
        val above = alert(AlertKind.PRICE_ABOVE, 100_000.0)

        val below = AlertRules.check(above, btc(99_999.99), NOW)
        val at = AlertRules.check(above, btc(100_000.0), NOW)
        val past = AlertRules.check(above, btc(100_000.01), NOW)

        assertEquals(AlertCheck(above, false, 99_999.99), below)
        assertEquals(AlertCheck(above.copy(firedAt = NOW), true, 100_000.0), at)
        assertEquals(AlertCheck(above.copy(firedAt = NOW), true, 100_000.01), past)
    }

    @Test fun aPriceAlertBelowFiresAtItsThresholdAndBelowIt() {
        val below = alert(AlertKind.PRICE_BELOW, 50_000.0)

        assertFalse(AlertRules.check(below, btc(50_000.01), NOW).fired)
        assertTrue(AlertRules.check(below, btc(50_000.0), NOW).fired)
        assertTrue(AlertRules.check(below, btc(42_000.0), NOW).fired)
    }

    /** The price is asked in the alert's own currency: a threshold in euros is not met by a price in dollars. */
    @Test fun aPriceIsComparedInTheAlertsCurrency() {
        val euros = alert(AlertKind.PRICE_ABOVE, 90_000.0, currency = "EUR")
        val market = Market(prices = mapOf("bitcoin/USD" to 95_000.0, "bitcoin/EUR" to 89_000.0))

        assertEquals(AlertCheck(euros, false, 89_000.0), AlertRules.check(euros, market, NOW))
    }

    @Test fun aMoveAlertFiresOnAMoveOfItsPercentEitherWay() {
        val move = alert(AlertKind.DAY_MOVE, 5.0)
        fun moved(percent: Double) = AlertRules.check(move, Market(moves = mapOf("bitcoin" to percent)), NOW)

        assertTrue(moved(5.0).fired)
        assertTrue(moved(-6.2).fired)
        assertFalse(moved(4.99).fired)
        assertFalse(moved(-4.99).fired)
        assertEquals(-6.2, moved(-6.2).seen)
    }

    @Test fun aDrawdownIsMeasuredFromTheHighestValueSeenSinceTheAlertWasSet() {
        val drawdown = PriceAlert("1", AlertKind.DRAWDOWN, null, 20.0, "USD", CREATED, peak = 1000.0)

        val higher = AlertRules.check(drawdown, Market(value = 1250.0), NOW)
        val lower = AlertRules.check(higher.alert, Market(value = 1100.0), NOW + MINUTE)
        val fallen = AlertRules.check(lower.alert, Market(value = 1000.0), NOW + 2 * MINUTE)

        assertEquals(AlertCheck(drawdown.copy(peak = 1250.0), false, 0.0), higher)
        assertEquals(AlertCheck(drawdown.copy(peak = 1250.0), false, 12.0), lower)
        assertEquals(AlertCheck(drawdown.copy(peak = 1250.0, firedAt = NOW + 2 * MINUTE), true, 20.0), fallen)
    }

    /** Set before the portfolio's value was known: its first value is the first peak. */
    @Test fun aDrawdownWithoutAPeakStartsFromTheFirstValueSeen() {
        val drawdown = alert(AlertKind.DRAWDOWN, 10.0, coin = null)

        val first = AlertRules.check(drawdown, Market(value = 500.0), NOW)

        assertEquals(AlertCheck(drawdown.copy(peak = 500.0), false, 0.0), first)
    }

    /** The coins held are noted at the first check that knows them; the peak stays. */
    @Test fun aDrawdownNotesTheCoinsHeldAtItsFirstCheck() {
        val drawdown = PriceAlert("1", AlertKind.DRAWDOWN, null, 20.0, "USD", CREATED, peak = 1000.0)

        val first = AlertRules.check(drawdown, Market(value = 900.0, held = BTC_ETH), NOW)

        assertEquals(AlertCheck(drawdown.copy(held = BTC_ETH), false, 10.0), first)
    }

    /** Half the portfolio sold at unchanged prices: the peak halves with it, nothing fell. */
    @Test fun aSaleIsNotAFall() {
        val drawdown = PriceAlert("1", AlertKind.DRAWDOWN, null, 20.0, "USD", CREATED, peak = 1000.0, held = BTC_ETH)

        val sold = AlertRules.check(drawdown, Market(value = 500.0, held = BTC, worth = mapOf(BTC_ETH to 1000.0)), NOW)

        assertEquals(AlertCheck(drawdown.copy(peak = 500.0, held = BTC), false, 0.0), sold)
    }

    /**
     * Prices 10 % below the peak (what was held is worth 900 of 1000), then as much again bought: the peak doubles
     * with the holdings and the fall of prices still shows.
     */
    @Test fun aPurchaseRaisesThePeakAndAFallOfPricesStillShows() {
        val drawdown = PriceAlert("1", AlertKind.DRAWDOWN, null, 10.0, "USD", CREATED, peak = 1000.0, held = BTC)
        val bought = Market(value = 1800.0, held = BTC_ETH, worth = mapOf(BTC to 900.0))

        val check = AlertRules.check(drawdown, bought, NOW)

        assertEquals(AlertCheck(drawdown.copy(peak = 2000.0, held = BTC_ETH, firedAt = NOW), true, 10.0), check)
    }

    /** What was held before has no price now (a coin since sold out): the peak starts over from the value now. */
    @Test fun whatWasHeldThatCannotBeValuedNowStartsThePeakOver() {
        val drawdown = PriceAlert("1", AlertKind.DRAWDOWN, null, 10.0, "USD", CREATED, peak = 1000.0, held = BTC_ETH)

        val check = AlertRules.check(drawdown, Market(value = 400.0, held = BTC), NOW)

        assertEquals(AlertCheck(drawdown.copy(peak = 400.0, held = BTC), false, 0.0), check)
    }

    /** No price, no move, no value, a value of zero: nothing fires and the alert stays as it was. */
    @Test fun whatIsNotKnownFiresNothingAndChangesNothing() {
        val drawdown = PriceAlert("1", AlertKind.DRAWDOWN, null, 20.0, "USD", CREATED, peak = 1000.0)
        val unknown = listOf(
            alert(AlertKind.PRICE_ABOVE, 1.0) to Market(),
            alert(AlertKind.PRICE_BELOW, 1_000_000.0) to Market(prices = mapOf("bitcoin/USD" to 0.0)),
            alert(AlertKind.PRICE_BELOW, 1_000_000.0) to Market(prices = mapOf("bitcoin/USD" to Double.NaN)),
            alert(AlertKind.DAY_MOVE, 1.0) to Market(),
            alert(AlertKind.DAY_MOVE, 1.0) to Market(moves = mapOf("bitcoin" to Double.NEGATIVE_INFINITY)),
            drawdown to Market(),
            drawdown to Market(value = 0.0),
            drawdown to Market(value = Double.NaN),
            drawdown.copy(held = BTC_ETH) to Market(held = BTC, worth = mapOf(BTC_ETH to 2000.0)),
        )

        for ((alert, market) in unknown) {
            val check = AlertRules.check(alert, market, NOW)
            assertEquals("${alert.kind}: ${alert.threshold}", AlertCheck(alert, false, null), check)
        }
    }

    @Test fun aFiredAlertStaysQuietForADayThenFiresAgainWhileMet() {
        val above = alert(AlertKind.PRICE_ABOVE, 100_000.0).copy(firedAt = NOW)

        val soon = AlertRules.check(above, btc(120_000.0), NOW + AlertRules.QUIET_MS - 1)
        val day = AlertRules.check(above, btc(120_000.0), NOW + AlertRules.QUIET_MS)

        assertEquals(AlertCheck(above, false, 120_000.0), soon)
        assertEquals(AlertCheck(above.copy(firedAt = NOW + AlertRules.QUIET_MS), true, 120_000.0), day)
    }

    /** A quiet drawdown still follows its peak, so the next day it is measured from the highest value since. */
    @Test fun aQuietDrawdownStillFollowsItsPeak() {
        val drawdown = PriceAlert("1", AlertKind.DRAWDOWN, null, 20.0, "USD", CREATED, peak = 1000.0, firedAt = NOW)

        val check = AlertRules.check(drawdown, Market(value = 1400.0), NOW + MINUTE)

        assertEquals(AlertCheck(drawdown.copy(peak = 1400.0), false, 0.0), check)
    }

    /** The phone's clock set back before the alert last fired: it is not kept quiet for longer than a day. */
    @Test fun aClockSetBackDoesNotKeepAnAlertQuiet() {
        val above = alert(AlertKind.PRICE_ABOVE, 100_000.0).copy(firedAt = NOW)

        assertTrue(AlertRules.check(above, btc(120_000.0), NOW - MINUTE).fired)
    }

    @Test fun anAlertThatIsNotMetKeepsWhenItLastFired() {
        val above = alert(AlertKind.PRICE_ABOVE, 100_000.0).copy(firedAt = NOW - 2 * AlertRules.QUIET_MS)

        val check = AlertRules.check(above, btc(90_000.0), NOW)

        assertEquals(AlertCheck(above, false, 90_000.0), check)
    }

    private companion object {
        const val CREATED = 1_765_000_000_000L
        const val NOW = 1_765_641_600_000L
        const val MINUTE = 60_000L
        val BTC = mapOf("bitcoin" to 1.0)
        val BTC_ETH = mapOf("bitcoin" to 1.0, "ethereum" to 10.0)
    }
}
