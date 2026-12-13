package com.coinfolio.portfolio.data.imports

import com.coinfolio.portfolio.domain.Deal
import com.coinfolio.portfolio.domain.Portfolio.BalanceOperation
import com.coinfolio.portfolio.domain.Portfolio.Purchase
import java.math.BigDecimal
import java.security.MessageDigest

/** What a side of a trade, or its fee, was in. */
sealed class Leg {
    /** US dollars, or a coin pegged to them (USDT, USDC and the like), counted as dollars: no balance of it is kept. */
    data object Usd : Leg()

    /** A currency other than US dollars, by its ISO code (EUR). */
    data class Money(val code: String) : Leg()

    /** A coin the app keeps: its CoinGecko [id] and its [symbol]. */
    data class Coin(val id: String, val symbol: String) : Leg()
}

/** [quantity] of [leg]. */
data class Amount(val leg: Leg, val quantity: Double)

/**
 * One trade as a file tells it, its assets already matched to the app's: [paid] for [received] on [date] (ISO), and
 * [fee] on top (null when there was none). [key] tells the trade apart from the others in its file and is the same
 * each time the file is read: the exchange's own number of the trade, or its time and figures as written.
 */
class Trade(val key: String, val date: String, val paid: Amount, val received: Amount, val fee: Amount? = null)

/** What a trade becomes. */
sealed class Outcome {
    /** The app's records of the trade: a purchase, a sale, or both with one id for a swap of coins. */
    data class Records(val purchase: Purchase?, val sale: BalanceOperation?) : Outcome()

    /** No coin the app keeps changed hands (a currency for dollars, one stablecoin for another): nothing to keep. */
    data object NoCoin : Outcome()

    /** The figures cannot be a trade: a side of nothing, a coin for itself, a fee larger than what it comes out of. */
    data object Invalid : Outcome()

    /** The USD price of [leg] on [date] is needed and not known. */
    data class NoPrice(val leg: Leg, val date: String) : Outcome()
}

/** USD for one coin or one unit of a currency on a day (ISO); null when it is not known. */
fun interface DayPrices {
    fun usd(leg: Leg, date: String): Double?
}

/**
 * The app's records of trades read from a file, made as its own forms make them:
 * - a coin bought for dollars (or a stablecoin): a purchase in USD; for another currency: a purchase paid in it,
 *   counted in USD at that day's rate;
 * - a coin sold for dollars (or a stablecoin): a sale; for another currency: a sale whose proceeds are counted in
 *   USD at that day's rate. Sales carry [note];
 * - a coin for another coin: a swap, a sale of the coin given and a purchase of the coin received under one id,
 *   both worth the coins given at that day's price (the coins received, when the given ones have no price).
 *
 * The price of a record is the trade's own, before fees. A fee in what was paid is paid on top of it; a fee in what
 * was received comes out of it (fewer coins, less money). A fee in anything else is counted in USD at that day's
 * price and added to what the coins cost, or taken from what the sale brought; that coin's own balance is not touched.
 *
 * A record's id comes from [source] and the trade's key: reading the same file again gives the same ids, so what the
 * app already has is not added twice. Trades with the same key in one file are told apart by their order in it.
 */
class TradeRecords(private val source: String, private val note: String, private val prices: DayPrices) {
    /** What each of [trades], in the order of their file, becomes. */
    fun of(trades: List<Trade>): List<Outcome> {
        val seen = HashMap<String, Int>()
        return trades.map { trade ->
            val nth = seen.getOrDefault(trade.key, 0)
            seen[trade.key] = nth + 1
            of(trade, hashOf(trade.key, nth))
        }
    }

    private fun of(trade: Trade, hash: String): Outcome = when {
        trade.paid.leg !is Leg.Coin && trade.received.leg !is Leg.Coin -> Outcome.NoCoin
        !valid(trade) -> Outcome.Invalid
        else -> try {
            Sides(trade).records(hash)
        } catch (unpriced: Unpriced) {
            Outcome.NoPrice(unpriced.leg, trade.date)
        }
    }

    private fun valid(trade: Trade): Boolean {
        val fee = trade.fee?.quantity ?: 0.0
        val figures = positive(trade.paid.quantity) && positive(trade.received.quantity)
        return figures && trade.paid.leg != trade.received.leg && (fee == 0.0 || positive(fee))
    }

    private fun positive(value: Double) = value.isFinite() && value > 0

    /** The first [ID_BYTES] bytes of SHA-256 of the source, the key and, for a repeated key, its turn; in hex. */
    private fun hashOf(key: String, nth: Int): String {
        val text = if (nth == 0) "$source\n$key" else "$source\n$key\n$nth"
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.take(ID_BYTES).joinToString("") { "%02x".format(it) }
    }

    /** USD for one unit of [leg] on [date]. */
    private fun usd(leg: Leg, date: String): Double = when (leg) {
        Leg.Usd -> 1.0
        else -> prices.usd(leg, date)?.takeIf { it.isFinite() && it > 0 } ?: throw Unpriced(leg)
    }

    /** The trade's sides with its fee in them: [gave] and [got] after a fee in either, [feeUsd] for one in neither. */
    private inner class Sides(private val trade: Trade) {
        private val paid = trade.paid.leg
        private val received = trade.received.leg
        private val date = trade.date
        val gave: Double
        val got: Double
        val feeUsd: Double

        init {
            val fee = trade.fee
            val feeQuantity = BigDecimal.valueOf(fee?.quantity ?: 0.0)
            gave = BigDecimal.valueOf(trade.paid.quantity)
                .let { if (fee?.leg == paid) it + feeQuantity else it }.toDouble()
            got = BigDecimal.valueOf(trade.received.quantity)
                .let { if (fee?.leg == received) it - feeQuantity else it }.toDouble()
            feeUsd = when {
                fee == null || fee.leg == paid || fee.leg == received -> 0.0
                else -> fee.quantity * usd(fee.leg, date)
            }
        }

        fun records(hash: String): Outcome = when {
            paid is Leg.Coin && received is Leg.Coin -> swap("swap_$hash", paid, received)
            received is Leg.Coin -> bought("imp_$hash", received)
            paid is Leg.Coin -> sold("imp_$hash", paid)
            else -> Outcome.NoCoin
        }

        private fun bought(id: String, coin: Leg.Coin): Outcome {
            val unitPrice = trade.paid.quantity / trade.received.quantity
            val purchase = when (val money = paid) {
                is Leg.Money -> {
                    val rate = usd(money, date)
                    Purchase(id, coin.id, got, date, Deal(money.code, unitPrice, gave + feeUsd / rate, rate))
                }
                else -> Purchase(id, coin.id, got, unitPrice, date, gave + feeUsd)
            }
            return if (got > 0) Outcome.Records(purchase, null) else Outcome.Invalid
        }

        private fun sold(id: String, coin: Leg.Coin): Outcome {
            val rate = usd(received, date)
            val proceeds = got * rate - feeUsd
            val unitPrice = trade.received.quantity / trade.paid.quantity * rate
            val sale = BalanceOperation.sale(id, coin.id, gave, unitPrice, proceeds, date, note)
            return if (got > 0 && proceeds >= 0) Outcome.Records(null, sale) else Outcome.Invalid
        }

        private fun swap(id: String, given: Leg.Coin, taken: Leg.Coin): Outcome {
            val value = prices.usd(given, date)?.takeIf { it.isFinite() && it > 0 }?.let { it * trade.paid.quantity }
                ?: (usd(taken, date) * trade.received.quantity)
            val sale = BalanceOperation.sale(id, given.id, gave, value / trade.paid.quantity, value, date,
                SWAP_NOTE + taken.symbol)
            val purchase = Purchase(id, taken.id, got, value / trade.received.quantity, date, value + feeUsd)
            return if (got > 0) Outcome.Records(purchase, sale) else Outcome.Invalid
        }
    }

    /** The USD price of [leg] is needed and not known. */
    private class Unpriced(val leg: Leg) : Exception("no price of $leg")

    private companion object {
        /** 16 bytes: 32 hex digits, with the prefix well within the 128 letters an id may have. */
        const val ID_BYTES = 16

        /** What the app's swap form writes on the sale of a swap, before the coin received. */
        const val SWAP_NOTE = "на "
    }
}
