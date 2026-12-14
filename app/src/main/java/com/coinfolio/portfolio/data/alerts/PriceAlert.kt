package com.coinfolio.portfolio.data.alerts

/** What an alert watches. */
enum class AlertKind {
    /** The price of a coin, in the alert's currency, at or above the alert's threshold. */
    PRICE_ABOVE,

    /** The price of a coin, in the alert's currency, at or below the alert's threshold. */
    PRICE_BELOW,

    /** The price of a coin moved, up or down, by the alert's threshold in percent or more over the last 24 hours. */
    DAY_MOVE,

    /**
     * The portfolio's value fell by the alert's threshold in percent or more from the highest value seen since the
     * alert was set.
     */
    DRAWDOWN,
    ;

    /** Whether the alert watches one coin, rather than the whole portfolio. */
    val aboutCoin: Boolean get() = this != DRAWDOWN

    /** Whether the threshold is a price, rather than percent. */
    val priced: Boolean get() = this == PRICE_ABOVE || this == PRICE_BELOW
}

/**
 * An alert set on this phone: its [kind], the [coin] it watches (a CoinGecko id; none for [AlertKind.DRAWDOWN]), its
 * [threshold] (a price in [currency], or percent), when it was set ([createdAt]) and when it last fired ([firedAt]),
 * in milliseconds since 1970. [peak] is, for a drawdown alert, the highest value of the portfolio seen since the alert
 * was set, in USD, and [held] how much of each coin (by CoinGecko id) the portfolio held when the peak was last
 * measured, to tell a sale or a purchase from a fall of prices. [symbol] is the coin's ticker as the app showed it when
 * the alert was set (BTC), for the notification; empty when not known.
 */
data class PriceAlert(
    val id: String,
    val kind: AlertKind,
    val coin: String?,
    val threshold: Double,
    val currency: String,
    val createdAt: Long,
    val peak: Double? = null,
    val firedAt: Long? = null,
    val symbol: String = "",
    val held: Map<String, Double>? = null,
)
