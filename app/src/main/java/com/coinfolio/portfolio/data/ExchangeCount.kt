package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.imports.Leg
import com.coinfolio.portfolio.domain.Portfolio.BalanceOperation
import com.coinfolio.portfolio.domain.Portfolio.FEE
import com.coinfolio.portfolio.domain.Portfolio.Purchase
import java.math.BigDecimal

/** What an exchange held at [time] of a coin, and its USD [price] then where the exchange told one. */
internal class Check(val time: Long, val quantity: BigDecimal, val price: Double?)

/** Each reading of an exchange's balances that showed a change, and the last reading, as checks of a coin. */
internal class Checks(private val history: ExchangeHistory, private val latest: Map<String, Double>) {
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

/** A difference worth this many dollars or less is not recorded: it waits until it is worth more. */
private const val CENT = 0.01

/** What the coin [leg] cost, as far as it is known, and the days it is not ([lacked]). */
internal class CoinPrices(private val terms: RecordTerms, private val leg: Leg) {
    /** The last USD price known of the coin: of a record, or the exchange's own at a reading. */
    var last: Double? = null
    val lacked = HashSet<Pair<Leg, String>>()

    /**
     * The USD price of the coin at [time]: the one [told] then, else the day's, else the last known, and the day's is
     * asked for when more than a cent's worth of [quantity] is waiting for it. Null when none is known.
     */
    fun at(time: Long, told: Double?, quantity: BigDecimal): Double? {
        val day = terms.day(time)
        val known = told ?: of(day)
        val price = known ?: last
        val small = price != null && quantity.toDouble() * price <= CENT
        if (known == null && !small) lacked += leg to day
        return price
    }

    /** What [quantity] was worth at [time], in USD; null when no price is known. */
    fun worth(quantity: BigDecimal, time: Long): Double? =
        (of(terms.day(time)) ?: last)?.let { quantity.toDouble() * it }

    /** Whether [quantity], missing in one's wallets at [time], is worth no more than what their networks take. */
    fun small(quantity: BigDecimal, time: Long): Boolean = worth(quantity, time)?.let { it <= DOLLAR } == true

    private fun of(day: String): Double? = terms.prices.usd(leg, day)?.takeIf(::told)

    private companion object {
        /** What a wallet pays its network for a transfer goes unrecorded until this many dollars are gone. */
        const val DOLLAR = 1.0
    }
}

/** [quantity] of [coin] bought at [price] on the day of [time]: an estimate, under [id]. */
private fun RecordTerms.came(coin: String, quantity: BigDecimal, time: Long, price: Double, id: String): Move {
    var coins = quantity.toDouble()
    if (BigDecimal.valueOf(coins) < quantity) coins = Math.nextUp(coins)
    return Move.In(time, Purchase(id, coin, coins, price, day(time), coins * price))
}

/**
 * One coin on one exchange, followed through its trades, its transfers and the checks of its balance, oldest first
 * ([PortfolioLedger]), and the records they come to. Its balance is kept as the app's sums keep it.
 */
internal class ExchangeCount(
    private val terms: RecordTerms,
    private val coin: String,
    val tickers: List<String>,
    private val notes: ExchangeLedger.Notes,
) {
    val purchases = ArrayList<Purchase>()
    val operations = ArrayList<BalanceOperation>()
    val estimated = HashSet<String>()
    val prices = CoinPrices(terms, Leg.Coin(coin, tickers.first()))
    private var held = BigDecimal.ZERO

    /** A difference from what the exchange holds is waiting for its price. */
    private var open = false

    /** An estimate the coin needed could not be recorded. */
    private var broken = false

    /** How many of one's own coins came here lately, and when: the exchange may tell of them before it counts them. */
    private var entered = BigDecimal.ZERO
    private var enteredAt = 0L

    /** The days whose price of the coin would make an estimate here better. */
    val unpriced: Set<Pair<Leg, String>> get() = prices.lacked

    /** Whether the records come to what the exchange holds. */
    val settled: Boolean get() = !open && !broken

    /** A trade changed the balance. */
    fun trade(move: Move) {
        if (move is Move.Out) {
            val short = move.change.negate().subtract(held)
            val id = terms.id("est", coin, move.sale.id)
            if (short.signum() > 0) estimate(terms.came(coin, short, move.time, move.sale.price, id), id)
        }
        keep(move)
    }

    /** The exchange was seen to hold [check]: whatever else happened since is worked out from the difference. */
    fun check(check: Check) {
        val gap = check.quantity.subtract(held)
        val uncounted = check.time - enteredAt < CREDIT_MILLIS && gap.signum() < 0 && gap.negate() <= entered
        if (gap.signum() == 0) open = false else if (!uncounted) differ(gap, check)
        check.price?.let { prices.last = it }
    }

    /**
     * [quantity] was sent from here to another place of one's own: neither a sale nor a record of any kind. How much
     * of it the records account for: that goes there with what was paid for it.
     */
    fun leave(quantity: BigDecimal): BigDecimal {
        val known = quantity.min(held).max(BigDecimal.ZERO)
        held -= known
        return known
    }

    /** [quantity] that the records account for came here from another place of one's own at [time]. */
    fun enter(quantity: BigDecimal, time: Long) {
        if (quantity.signum() == 0) return
        held += quantity
        entered = if (time - enteredAt < CREDIT_MILLIS) entered + quantity else quantity
        enteredAt = time
    }

    /** The network's fee of the transfer [id], [quantity] of the coin, as far as there is any here. */
    fun fee(quantity: BigDecimal, time: Long, id: String) {
        val note = BalanceOperation(terms.id("net", id), coin, FEE, -quantity.toDouble(), terms.day(time), notes.sold)
        val move = Move.Out(time, note)
        if (quantity <= held && move.valid()) keep(move)
    }

    /** [quantity] that had gone from here to one's wallets is there no more at [time]. */
    fun missed(quantity: BigDecimal, time: Long) {
        val price = prices.at(time, null, quantity)
        val id = terms.id("est", coin, "wallets", time)
        held += quantity
        if (price == null) broken = true else estimate(went(quantity, time, price, id), id)
    }

    /** The exchange holds [gap] more of the coin (fewer, below zero) than the records come to. */
    private fun differ(gap: BigDecimal, check: Check) {
        val price = prices.at(check.time, check.price, gap.abs())
        val small = price != null && gap.abs().toDouble() * price <= CENT
        open = price == null
        if (price != null && !small) {
            val id = terms.id("est", coin, check.time)
            val came = gap.signum() > 0
            val move = if (came) terms.came(coin, gap, check.time, price, id) else went(-gap, check.time, price, id)
            estimate(move, id)
        }
    }

    /** [quantity] sold at [price] on the day of [time]: an estimate, under [id]. */
    private fun went(quantity: BigDecimal, time: Long, price: Double, id: String): Move {
        var coins = quantity.toDouble()
        if (BigDecimal.valueOf(coins) > held) coins = Math.nextDown(coins)
        return Move.Out(time, BalanceOperation.sale(id, coin, coins, price, coins * price, terms.day(time), notes.left))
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
            is Move.In -> purchases += move.purchase.also { prices.last = it.price }
            is Move.Out -> operations += move.sale.also { if (it.isPriced) prices.last = it.price }
        }
    }

    private companion object {
        /** How long after the exchange first tells of a deposit its balance may still be without it. */
        const val CREDIT_MILLIS = 3 * 60 * 60 * 1000L
    }
}
