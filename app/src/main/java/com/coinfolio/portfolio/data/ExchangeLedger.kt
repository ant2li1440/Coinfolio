package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.imports.DayPrices
import com.coinfolio.portfolio.data.imports.Leg
import com.coinfolio.portfolio.domain.Deal
import com.coinfolio.portfolio.domain.Portfolio.BalanceOperation
import com.coinfolio.portfolio.domain.Portfolio.Purchase
import java.math.BigDecimal
import java.time.ZoneId

/**
 * What an exchange's history comes to as records of a portfolio: [purchases] and [operations] (sales) that, counted
 * as the app counts any records, leave of each coin what the exchange holds of it.
 */
class ExchangeRecords(
    val purchases: List<Purchase>,
    val operations: List<BalanceOperation>,
    /** The ids of the records that are the app's estimates: coins that came or went without a trade it knows. */
    val estimated: Set<String>,
    /** The exchange's assets, by ticker, that the records account for; the others it knows by their balance alone. */
    val covered: Set<String>,
    /** The USD prices, by coin or currency and day, that would let more be recorded once they are known. */
    val unpriced: Set<Pair<Leg, String>>,
    /** What the app's estimate was of each record that the user has corrected ([with]), by the record's id. */
    val corrected: Map<String, Estimate> = emptyMap(),
) {
    /**
     * These records with the estimates among them as [corrections] say they were, by the estimate's id. A corrected
     * record is no estimate any more, and [corrected] tells what the estimate was. A correction of no estimate here
     * (its coins are explained since, or it is another exchange's) changes nothing, and neither does one that the
     * app's rules refuse: that estimate stays the app's.
     */
    fun with(corrections: Map<String, Correction>): ExchangeRecords {
        val was = HashMap<String, Estimate>()
        fun <T> said(id: String, date: String, price: Double, record: T, correct: Correction.(T) -> T): T {
            val correction = corrections[id]?.takeIf { id in estimated } ?: return record
            return try {
                correction.correct(record).also { was[id] = Estimate(date, price) }
            } catch (ignored: IllegalArgumentException) {
                record
            }
        }
        val bought = purchases.map { said(it.id, it.date, it.price, it, Correction::of) }
        val moved = operations.map { said(it.id, it.date, it.price, it, Correction::of) }
        return if (was.isEmpty()) this else ExchangeRecords(bought.sortedBy { it.date }, moved,
            estimated - was.keys, covered, unpriced, was)
    }
}

/**
 * The records of an exchange worked out from what is kept of it ([ExchangeHistory]): its trades as the app records
 * trades ([TradeMoves]), and, since trades never tell all, whatever else it takes to come to what the exchange was
 * seen to hold each time its balances were read:
 * - coins that are there and no trade brought (bought before the exchange's trades reach, moved in, earned) are a
 *   purchase at the price of the day they were first seen, an estimate;
 * - coins sold that the app had not seen come are such a purchase on the day of the sale, at the sale's own price;
 * - coins that are gone and no trade took (moved out) are a sale at the price of the day they were first missed,
 *   an estimate too.
 * A difference worth a cent or less is left for later.
 *
 * The price of such a day is the exchange's own of that reading where it told one, else the day's ([DayPrices]).
 * While neither is known (the day is not over, or the price is still to be found) the difference is counted at the
 * last price the app knows of the coin, and the day is told in [ExchangeRecords.unpriced].
 *
 * A coin with a difference and no price known of it at all, or whose estimate the app's rules refuse, gets no
 * records: it stays known by its balance alone, as every asset of an exchange was before, and so do assets that
 * are no coin of the app's (a currency, a ticker it does not know).
 *
 * Nothing is remembered between two workings-out: the same history and prices give the same records under the same
 * ids, and more trades read or prices found give better ones. An estimate's id tells the coin and the reading of
 * balances that showed the difference (or the sale that needed the coins), so it stays as more history is read.
 */
class ExchangeLedger(
    exchange: String,
    /** The id of the coin an asset of the exchange is, by its ticker; null for one the app knows no coin for. */
    private val coin: (String) -> String?,
    prices: DayPrices,
    zone: ZoneId,
    private val notes: Notes,
) {
    /** What is written on a sale made on the exchange ([sold]) and on one for coins that left it ([left]). */
    class Notes(val sold: String, val left: String)

    private val terms = RecordTerms(exchange, coin, prices, zone)

    /**
     * The records of [history]. [latest] are the USD prices of the exchange's assets, by ticker, as they were when
     * its balances were last read.
     */
    fun of(history: ExchangeHistory, latest: Map<String, Double>): ExchangeRecords {
        val made = TradeMoves(terms, notes.sold).of(history.trades)
        val moves = made.moves.groupBy { it.coin }
        val tickers = tickers(history)
        val checks = Checks(history, latest)
        val walks = tickers.map { (coin, of) ->
            Walk(coin, of).apply { run(moves[coin].orEmpty(), checks.of(of)) }
        }
        val settled = walks.filter { it.settled }
        return ExchangeRecords(
            settled.flatMap { it.purchases }.sortedBy { it.date },
            settled.flatMap { it.operations }.sortedBy { it.date },
            settled.flatMapTo(HashSet()) { it.estimated },
            settled.flatMapTo(LinkedHashSet()) { it.tickers },
            made.unpriced + walks.flatMap { it.unpriced },
        )
    }

    /** The exchange's assets that are coins of the app's, by coin: every one ever held, traded or paid a fee in. */
    private fun tickers(history: ExchangeHistory): Map<String, List<String>> {
        val traded = history.trades.flatMap { listOfNotNull(it.base, it.quote, it.fee?.asset) }
        return (history.assets() + traded).distinct().filter { it !in Deal.CURRENCIES }
            .mapNotNull { ticker -> coin(ticker)?.let { it to ticker } }
            .groupBy({ it.first }, { it.second })
    }

    /** What the exchange held at [time] of a coin, and its USD [price] then where the exchange told one. */
    private class Check(val time: Long, val quantity: BigDecimal, val price: Double?)

    /** Each reading of the exchange's balances that showed a change, and the last reading, as checks of a coin. */
    private class Checks(private val history: ExchangeHistory, private val latest: Map<String, Double>) {
        /** What the exchange held after each sighting, by ticker. */
        private val states: List<Map<String, Double>>

        init {
            val held = HashMap<String, Double>()
            states = history.sightings.map { sighting ->
                for ((asset, balance) in sighting.changed) held[asset] = balance.quantity
                HashMap(held)
            }
        }

        fun of(tickers: List<String>): List<Check> {
            val checks = history.sightings.mapIndexed { index, sighting ->
                val quoted = tickers.firstNotNullOfOrNull { sighting.changed[it]?.price }
                Check(sighting.at, quantity(states[index], tickers), price(tickers, quoted))
            }
            val last = history.sightings.lastOrNull()?.at ?: 0
            val quoted = tickers.firstNotNullOfOrNull { latest[it] }
            val now = Check(history.seenAt, quantity(states.lastOrNull().orEmpty(), tickers), price(tickers, quoted))
            return if (history.seenAt > last) checks + now else checks
        }

        private fun quantity(state: Map<String, Double>, tickers: List<String>): BigDecimal =
            tickers.fold(BigDecimal.ZERO) { sum, ticker -> sum.add(BigDecimal.valueOf(state[ticker] ?: 0.0)) }

        /** A coin pegged to dollars is worth one; another what the exchange [quoted], where that is a price. */
        private fun price(tickers: List<String>, quoted: Double?): Double? =
            if (tickers.any { it in Exchanges.STABLE }) 1.0 else quoted?.takeIf(::told)
    }

    /** One coin followed through its moves and checks, oldest first, its balance kept as the app's sums keep it. */
    private inner class Walk(private val coin: String, val tickers: List<String>) {
        val purchases = ArrayList<Purchase>()
        val operations = ArrayList<BalanceOperation>()
        val estimated = HashSet<String>()
        val unpriced = HashSet<Pair<Leg, String>>()
        private val leg = Leg.Coin(coin, tickers.first())
        private var held = BigDecimal.ZERO

        /** The last USD price known of the coin: of a record, or the exchange's own at a reading. */
        private var last: Double? = null

        /** A difference from what the exchange holds is waiting for its price. */
        private var open = false

        /** An estimate the coin needed could not be recorded. */
        private var broken = false

        /** Whether the records come to what the exchange holds. */
        val settled: Boolean get() = !open && !broken

        fun run(moves: List<Move>, checks: List<Check>) {
            var next = 0
            for (check in checks) {
                while (next < moves.size && moves[next].time <= check.time) take(moves[next++])
                settle(check)
            }
            while (next < moves.size) take(moves[next++])
        }

        private fun take(move: Move) {
            if (move is Move.Out) {
                val short = move.change.negate().subtract(held)
                if (short.signum() > 0) came(short, move.time, move.sale.price, terms.id("est", coin, move.sale.id))
            }
            keep(move)
        }

        private fun settle(check: Check) {
            val gap = check.quantity.subtract(held)
            if (gap.signum() != 0) differ(gap, check) else open = false
            check.price?.let { last = it }
        }

        /** The exchange holds [gap] more of the coin (fewer, below zero) than the records come to. */
        private fun differ(gap: BigDecimal, check: Check) {
            val day = terms.day(check.time)
            val known = check.price ?: terms.prices.usd(leg, day)?.takeIf(::told)
            val price = known ?: last
            val small = price != null && gap.abs().toDouble() * price <= CENT
            if (known == null && !small) unpriced += leg to day
            open = price == null
            if (price != null && !small) {
                val id = terms.id("est", coin, check.time)
                if (gap.signum() > 0) came(gap, check.time, price, id) else went(gap.negate(), check.time, price, id)
            }
        }

        /** Records [quantity] as bought at [price] on the day of [time]: an estimate, under [id]. */
        private fun came(quantity: BigDecimal, time: Long, price: Double, id: String) {
            var coins = quantity.toDouble()
            if (BigDecimal.valueOf(coins) < quantity) coins = Math.nextUp(coins)
            estimate(Move.In(time, Purchase(id, coin, coins, price, terms.day(time), coins * price)), id)
        }

        /** Records [quantity] as sold at [price] on the day of [time]: an estimate, under [id]. */
        private fun went(quantity: BigDecimal, time: Long, price: Double, id: String) {
            var coins = quantity.toDouble()
            if (BigDecimal.valueOf(coins) > held) coins = Math.nextDown(coins)
            val sale = BalanceOperation.sale(id, coin, coins, price, coins * price, terms.day(time), notes.left)
            estimate(Move.Out(time, sale), id)
        }

        /** Keeps the estimate [move]; one the app's rules refuse leaves the coin without records. */
        private fun estimate(move: Move, id: String) {
            if (move.valid()) {
                estimated += id
                keep(move)
            } else {
                broken = true
            }
        }

        private fun keep(move: Move) {
            held = held.add(move.change)
            when (move) {
                is Move.In -> purchases += move.purchase.also { last = it.price }
                is Move.Out -> operations += move.sale.also { last = it.price }
            }
        }
    }

    private companion object {
        /** A difference worth this many dollars or less is not recorded: it waits until it is worth more. */
        const val CENT = 0.01
    }
}
