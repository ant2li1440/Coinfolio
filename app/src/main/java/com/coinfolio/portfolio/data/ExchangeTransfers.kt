package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.Exchanges.Credentials
import com.coinfolio.portfolio.data.wallets.PublicMark

/**
 * Coins that came to an exchange from outside ([incoming]) or left it, as the exchange tells it: at [time]
 * (milliseconds) the balance of [asset] changed by [quantity], and a [fee] was taken over that, if any. [id] is the
 * transfer's own among all the transfers of its exchange. [mark] tells the two ends apart from others.
 */
@Suppress("LongParameterList") // all that an exchange tells of one
class ExchangeTransfer(
    val id: String,
    val time: Long,
    val incoming: Boolean,
    val asset: String,
    val quantity: Double,
    val mark: TransferMark,
    val fee: TradeFee? = null,
)

/**
 * What a transfer is recognised by: the address at its other end ([address]: where the coins went, or, when the
 * exchange tells it, where they came from) and its transaction ([tx]). Both as marks ([PublicMark]) and not as they
 * are: a mark is enough to tell one's own address, and the file kept shows none.
 */
class TransferMark(val address: String?, val tx: String?) {
    companion object {
        /** The marks of what an exchange wrote: an empty text is none. */
        fun of(address: String?, tx: String?) =
            TransferMark(address?.let(PublicMark::ofAddress), tx?.let(PublicMark::ofTransaction))
    }
}

/**
 * What one reading of an exchange's transfers gave: the [transfers] found, in no order (some may have been given
 * before); the [cursor] to read on from; whether there is [more] to read now, or the reading has caught up; and
 * whether some transfer is [underWay] still: it is not told of here until it is over.
 */
class TransferPage(
    val transfers: List<ExchangeTransfer>,
    val cursor: String,
    val more: Boolean,
    val underWay: Boolean = false,
)

/** An exchange read for its deposits and withdrawals of coins with a key that only reads. */
internal interface TransferSource {
    /**
     * Reads on from [cursor] ("" the first time, then the cursor of the page before) with a few requests at most, at
     * [now] (milliseconds). A reading asked for after one that had no more looks for what was moved since. Throws an
     * ExchangeException when the exchange refuses or is not reached; the reading is then asked again from the same
     * cursor.
     */
    fun transfers(cursor: String, now: Long): TransferPage
}

/** How [exchange]'s transfers are read with [credentials]; null for an exchange whose transfers are not read. */
internal fun transferSourceOf(exchange: String, credentials: Credentials): TransferSource? = when (exchange) {
    Exchanges.BINANCE -> BinanceTransfers(BinanceClient(credentials))
    Exchanges.OKX -> OkxTransfers(OkxClient(credentials))
    else -> null
}
