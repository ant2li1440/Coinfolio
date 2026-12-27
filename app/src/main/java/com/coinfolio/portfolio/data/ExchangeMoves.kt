package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.imports.Amount
import com.coinfolio.portfolio.data.imports.DayPrices
import com.coinfolio.portfolio.data.imports.Leg
import com.coinfolio.portfolio.data.imports.Outcome
import com.coinfolio.portfolio.data.imports.Trade
import com.coinfolio.portfolio.data.imports.TradeRecords
import com.coinfolio.portfolio.domain.Deal
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.Portfolio.BalanceOperation
import com.coinfolio.portfolio.domain.Portfolio.Purchase
import java.math.BigDecimal
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId

/** A change of a coin's balance on an exchange at [time] (milliseconds) that the app has a record for. */
internal sealed class Move {
    abstract val time: Long

    /** The coin, by its id. */
    abstract val coin: String

    /** By how much the balance changed: above zero for coins that came. */
    abstract val change: BigDecimal

    /** Coins that came, as the [purchase] that records them. */
    class In(override val time: Long, val purchase: Purchase) : Move() {
        override val coin: String get() = purchase.coin
        override val change: BigDecimal get() = BigDecimal.valueOf(purchase.quantity)
    }

    /** Coins that went, as the [sale] that records them. */
    class Out(override val time: Long, val sale: BalanceOperation) : Move() {
        override val coin: String get() = sale.coin
        override val change: BigDecimal get() = BigDecimal.valueOf(sale.quantity)
    }

    /** Whether the app's own rules take the record. */
    fun valid(): Boolean = try {
        when (this) {
            is In -> Portfolio.validate(purchase)
            is Out -> Portfolio.validate(sale)
        }
        true
    } catch (ignored: IllegalArgumentException) {
        false
    }
}

/** What records of an exchange are made with: how its assets are the app's coins, and what things cost on a day. */
internal class RecordTerms(
    /** The exchange, by its id. */
    val exchange: String,
    /** The id of the coin an asset of the exchange is, by its ticker; null for one the app knows no coin for. */
    val coin: (String) -> String?,
    val prices: DayPrices,
    /** Where the days of records are counted: the user's own zone, as the app's forms date a purchase. */
    val zone: ZoneId,
) {
    /** The ISO day of [time] (milliseconds). */
    fun day(time: Long): String = Instant.ofEpochMilli(time).atZone(zone).toLocalDate().toString()

    /** The id of a record of [kind] told apart from the others of its exchange by [parts]. */
    fun id(kind: String, vararg parts: Any): String {
        val text = (listOf("exchange:$exchange") + parts.map { it.toString() }).joinToString("\n")
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return kind + "_" + digest.take(ID_BYTES).joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val ID_BYTES = 16
    }
}

/**
 * The trades an exchange told, made into the app's records as the trades of a file are ([TradeRecords]): a coin
 * bought or sold for dollars or a coin pegged to them at the trade's own figures, for a currency at its rate of the
 * day, for another coin as a swap at the price of the day.
 *
 * Unlike a file's trades, these have to leave every balance as the exchange has it, so there is more to a trade:
 * - a coin pegged to dollars is held on an exchange, not only paid with: what a trade took of it is a sale of it at
 *   one dollar, and what a trade brought of it a purchase at one dollar;
 * - a fee in a coin that is neither side of its trade is a sale of that coin at the price of the day (its worth is in
 *   the cost of what was bought already).
 *
 * A trade is left out whole when the app knows no coin for a side of it, when a price it needs is not known (it is
 * told in [Made.unpriced], to be found), or when the app's rules refuse one of its records. What it changed then
 * shows as a difference from what the exchange holds, like anything else that happened without a trade.
 */
internal class TradeMoves(private val terms: RecordTerms, private val note: String) {
    /** The [moves] of the trades, oldest first, and the prices that the trades left out need. */
    class Made(val moves: List<Move>, val unpriced: Set<Pair<Leg, String>>)

    fun of(trades: List<ExchangeTrade>): Made {
        val told = trades.sortedWith(compareBy({ it.time }, { it.id })).mapNotNull { t -> trade(t)?.let { t to it } }
        val outcomes = TradeRecords("exchange:${terms.exchange}", note, terms.prices).of(told.map { it.second })
        val moves = ArrayList<Move>()
        val unpriced = LinkedHashSet<Pair<Leg, String>>()
        for ((index, outcome) in outcomes.withIndex()) {
            val (from, trade) = told[index]
            when (outcome) {
                is Outcome.Records -> moves += whole(recorded(from, outcome) + cash(from, trade) + fee(from, trade))
                is Outcome.NoPrice -> unpriced += outcome.leg to outcome.date
                Outcome.NoCoin -> moves += whole(cash(from, trade))
                Outcome.Invalid -> Unit
            }
        }
        return Made(moves, unpriced)
    }

    /** [moves], or none of them when one is not valid. */
    private fun whole(moves: List<Move>) = if (moves.all(Move::valid)) moves else emptyList()

    private fun leg(asset: String): Leg? = when (asset) {
        in Exchanges.STABLE -> Leg.Usd
        in Deal.CURRENCIES -> Leg.Money(asset)
        else -> terms.coin(asset)?.let { Leg.Coin(it, asset) }
    }

    /** What was paid in the quote asset, or received in it: the quantity at the price, as decimals multiply. */
    private fun worth(t: ExchangeTrade) =
        BigDecimal.valueOf(t.filled.quantity).multiply(BigDecimal.valueOf(t.filled.price))

    private fun trade(t: ExchangeTrade): Trade? {
        val base = leg(t.base)?.let { Amount(it, t.filled.quantity) }
        val quote = leg(t.quote)?.let { Amount(it, worth(t).toDouble()) }
        val fee = t.fee?.let { fee -> leg(fee.asset)?.let { Amount(it, fee.quantity) } }
        val day = terms.day(t.time)
        return when {
            base == null || quote == null -> null
            t.filled.buy -> Trade(t.id, day, quote, base, fee)
            else -> Trade(t.id, day, base, quote, fee)
        }
    }

    private fun recorded(t: ExchangeTrade, records: Outcome.Records): List<Move> =
        listOfNotNull(records.purchase?.let { Move.In(t.time, it) }, records.sale?.let { Move.Out(t.time, it) })

    /** What the trade changed of each coin pegged to dollars that it touched, as records of that coin at one dollar. */
    private fun cash(t: ExchangeTrade, trade: Trade): List<Move> {
        val changes = LinkedHashMap<String, BigDecimal>()
        val quantity = BigDecimal.valueOf(t.filled.quantity)
        changes[t.base] = if (t.filled.buy) quantity else quantity.negate()
        changes.merge(t.quote, if (t.filled.buy) worth(t).negate() else worth(t), BigDecimal::add)
        t.fee?.let { changes.merge(it.asset, BigDecimal.valueOf(it.quantity).negate(), BigDecimal::add) }
        return changes.filterKeys { it in Exchanges.STABLE }.mapNotNull { (asset, change) ->
            terms.coin(asset)?.let { coin -> dollars(t, trade.date, coin, asset, change) }
        }
    }

    private fun dollars(t: ExchangeTrade, day: String, coin: String, asset: String, change: BigDecimal): Move? {
        val id = terms.id("cash", t.id, asset)
        val quantity = change.abs().toDouble()
        return when (change.signum()) {
            1 -> Move.In(t.time, Purchase(id, coin, quantity, 1.0, day, quantity))
            -1 -> Move.Out(t.time, BalanceOperation.sale(id, coin, quantity, 1.0, quantity, day, note))
            else -> null
        }
    }

    /** The fee, where it was taken in a coin that is neither side of the trade: a sale of it at the day's price. */
    private fun fee(t: ExchangeTrade, trade: Trade): List<Move> {
        val taken = t.fee?.takeIf { it.asset != t.base && it.asset != t.quote }
        val coin = trade.fee?.leg as? Leg.Coin
        val price = if (taken == null || coin == null) null else terms.prices.usd(coin, trade.date)
        return if (taken == null || coin == null || price == null) {
            emptyList()
        } else {
            val worth = taken.quantity * price
            val id = terms.id("fee", t.id, coin.symbol)
            listOf(Move.Out(t.time, BalanceOperation.sale(id, coin.id, taken.quantity, price, worth, trade.date, note)))
        }
    }
}
