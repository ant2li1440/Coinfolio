package com.coinfolio.portfolio.data.alerts

import kotlin.math.abs

/** What alerts are checked against; null for what is not known now. */
interface AlertMarket {
    /** The price of [coin] in [currency]. */
    fun price(coin: String, currency: String): Double?

    /** How much the price of [coin] moved over the last 24 hours, in percent. */
    fun dayMove(coin: String): Double?

    /** The value of the portfolio, in USD. */
    fun portfolio(): Double?
}

/**
 * One check: the [alert] as it is after it (its peak, when it last fired), whether it [fired] now, and what was
 * [seen]: the price, the move over 24 hours or the drawdown in percent, if it was known.
 */
data class AlertCheck(val alert: PriceAlert, val fired: Boolean, val seen: Double?)

/**
 * When an alert fires: once what it watches meets its threshold, then not again within [QUIET_MS] of firing however
 * long it stays met, and again once it is met after that. What is not known now (no price, no portfolio value, a value
 * of zero) fires nothing and changes nothing. A drawdown is measured from the highest value of the portfolio seen at a
 * check since the alert was set, so a peak between two checks is not seen.
 */
object AlertRules {
    /** How long an alert stays quiet after it fired: a day. */
    const val QUIET_MS = 24L * 60 * 60 * 1000

    private const val PERCENT = 100.0

    fun check(alert: PriceAlert, market: AlertMarket, now: Long): AlertCheck {
        val watched = if (alert.kind == AlertKind.DRAWDOWN) {
            alert.copy(peak = peak(alert.peak, positive(market.portfolio())))
        } else {
            alert
        }
        val seen = seen(watched, market)
        val met = seen != null && when (alert.kind) {
            AlertKind.PRICE_BELOW -> seen <= alert.threshold
            AlertKind.DAY_MOVE -> abs(seen) >= alert.threshold
            AlertKind.PRICE_ABOVE, AlertKind.DRAWDOWN -> seen >= alert.threshold
        }
        val fired = met && !quiet(alert.firedAt, now)
        return AlertCheck(if (fired) watched.copy(firedAt = now) else watched, fired, seen)
    }

    /** Whether an alert that last fired at [firedAt] is quiet at [now]; not if the clock went back since. */
    private fun quiet(firedAt: Long?, now: Long) = firedAt != null && now >= firedAt && now - firedAt < QUIET_MS

    private fun peak(peak: Double?, value: Double?): Double? = if (value == null) peak else maxOf(peak ?: value, value)

    private fun seen(alert: PriceAlert, market: AlertMarket): Double? {
        val coin = alert.coin
        return when (alert.kind) {
            AlertKind.PRICE_ABOVE, AlertKind.PRICE_BELOW -> coin?.let { positive(market.price(it, alert.currency)) }
            AlertKind.DAY_MOVE -> coin?.let { market.dayMove(it)?.takeIf { move -> move.isFinite() } }
            AlertKind.DRAWDOWN -> drawdown(alert.peak, positive(market.portfolio()))
        }
    }

    /** How far [value] is below [peak], in percent of [peak]. */
    private fun drawdown(peak: Double?, value: Double?): Double? =
        if (peak == null || value == null) null else (peak - value) * PERCENT / peak

    private fun positive(value: Double?): Double? = value?.takeIf { it.isFinite() && it > 0 }
}
