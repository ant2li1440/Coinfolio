package com.coinfolio.portfolio.data

import android.content.Context

/**
 * A [position] in the earn product [source] of an exchange, or on the network so called, at the USD [price] of its
 * coin. [coin] is the coin's CoinGecko id where it is known: exchanges tell a ticker only.
 */
class Stake(val source: String, val position: EarnPosition, val price: Double?, val coin: String? = null) {
    val value: Double? get() = price?.let { it * position.amount }
}

/**
 * What one [holder] has put to earn, an exchange in its products or a wallet on its networks: what was read of each
 * ([readings]) and every position in them, the largest value first ([stakes]). [prices], in USD, and [coins], the
 * CoinGecko ids known, are by ticker.
 */
class StakePlace(
    val holder: String,
    val readings: List<EarnReading>,
    internal val prices: Map<String, Double>,
    coins: Map<String, String> = emptyMap(),
) {
    val stakes: List<Stake> = readings.flatMap { reading ->
        reading.positions.map { Stake(reading.source, it, prices[it.asset], coins[it.asset]) }
    }.sortedByDescending { it.value ?: -1.0 }

    /** The sum of the priced positions. */
    val value: Double get() = stakes.sumOf { it.value ?: 0.0 }
}

/** The sums of the positions in all [places] as of [now], in USD. */
class StakeSums(places: List<StakePlace>, now: Long) {
    private val stakes = places.flatMap { it.stakes }
    private val rated = stakes.mapNotNull { stake ->
        stake.position.terms.rate?.let { rate -> stake.value?.let { it to rate.yearly } }
    }
    private val rewards = places.flatMap { place ->
        place.stakes.flatMap { it.position.rewards }.map { it.asset to place.prices[it.asset]?.times(it.amount) }
    }

    val count: Int = stakes.size
    val value: Double = places.sumOf { it.value }

    /** What the positions of a known rate bring in a year at that rate; null when none has one. */
    val yearly: Double? = rated.sumOf { (value, rate) -> value * rate }.takeIf { rated.isNotEmpty() }

    /** The yearly rate of those positions together, as a fraction. */
    val rate: Double? = yearly?.let { sum -> rated.sumOf { it.first }.takeIf { it > 0 }?.let { sum / it } }

    /** What the rewards told of are worth now; null when none has a price. */
    val rewarded: Double? = rewards.mapNotNull { it.second }.takeIf { it.isNotEmpty() }?.sum()

    /** The coins of the rewards without a price: not in [rewarded]. */
    val unpriced: List<String> = rewards.filter { it.second == null }.map { it.first }.distinct()

    /** The next day coins come back, those put in again by themselves aside; null when none are waited for. */
    val next: Long? = stakes.map { it.position.terms }.filter { it.renews != true }.mapNotNull { it.until }
        .filter { it > now }.minOrNull()
}

/** The positions in the earn products of the connected exchanges, as each was last read. */
object Stakes {
    /** Those counted in the portfolio [book] (null is the main one): each exchange with a position or a failure. */
    @JvmStatic
    fun of(c: Context, book: String?): List<StakePlace> =
        Exchanges.ALL.filter { Exchanges.countedIn(c, it, book) }.mapNotNull { place(c, it) }
            .filter { place -> place.stakes.isNotEmpty() || place.readings.any { it.failure != null } }

    /** How many positions are on exchanges counted in other portfolios than [book]. */
    @JvmStatic
    fun elsewhere(c: Context, book: String?): Int =
        Exchanges.ALL.filter { Exchanges.connected(c, it) && !Exchanges.countedIn(c, it, book) }
            .sumOf { place(c, it)?.stakes?.size ?: 0 }

    private fun place(c: Context, exchange: String): StakePlace? = Exchanges.last(c, exchange)?.let { held ->
        val prices = held.balances.mapNotNull { b -> b.price?.let { b.asset to it } }.toMap()
        StakePlace(exchange, held.earn, prices)
    }
}
