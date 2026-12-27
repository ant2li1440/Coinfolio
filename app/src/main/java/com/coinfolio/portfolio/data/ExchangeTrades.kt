package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.Exchanges.Credentials

/**
 * One fill of an order on an exchange's spot market, as the exchange tells it: at [time] (milliseconds) some of
 * [base] was bought for [quote], or sold for it ([filled]), and a [fee] was taken for it, if any. [id] is the
 * fill's own among all the fills of its exchange.
 */
class ExchangeTrade(
    val id: String,
    val time: Long,
    val base: String,
    val quote: String,
    val filled: TradeFill,
    val fee: TradeFee?,
)

/** What a fill moved: [quantity] of the base, bought ([buy]) or sold, at [price] of the quote each. */
class TradeFill(val buy: Boolean, val quantity: Double, val price: Double)

/** What an exchange took for a fill: [quantity] of [asset]. */
class TradeFee(val quantity: Double, val asset: String)

/**
 * What one reading of an exchange's trades gave: the [trades] found, in no order (some may have been given before);
 * the [cursor] to read on from; and whether there is [more] to read now, or the reading has caught up.
 */
class TradePage(val trades: List<ExchangeTrade>, val cursor: String, val more: Boolean)

/** An exchange read for its spot trades with a key that only reads. */
internal interface TradeSource {
    /**
     * Reads on from [cursor] ("" the first time, then the cursor of the page before) with a few requests at most,
     * so that the caller can pause between readings and keep what is read so far. [held] are the assets on the
     * exchange now, for an exchange that tells its trades pair by pair. A reading asked for after one that had no
     * more looks for what was traded since. Throws an ExchangeException when the exchange refuses or is not reached;
     * the reading is then asked again from the same cursor.
     */
    fun trades(cursor: String, held: Set<String>): TradePage
}

/** Whether [exchange] is one whose trades the app reads. */
internal fun readsTrades(exchange: String) = exchange == Exchanges.BINANCE || exchange == Exchanges.OKX

/** How [exchange]'s trades are read with [credentials]; null for an exchange whose trades the app does not read. */
internal fun tradeSourceOf(exchange: String, credentials: Credentials): TradeSource? = when (exchange) {
    Exchanges.BINANCE -> BinanceTrades(BinanceClient(credentials))
    Exchanges.OKX -> OkxTrades(OkxClient(credentials))
    else -> null
}

/** A quantity or price an exchange can have told: above zero and finite. */
internal fun told(number: Double) = number > 0 && number.isFinite()
