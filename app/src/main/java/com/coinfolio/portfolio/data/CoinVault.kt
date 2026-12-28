package com.coinfolio.portfolio.data

import java.math.BigDecimal

/** [quantity] of a coin on its way to the wallets or from them, as an exchange told at [time] (milliseconds). */
internal class OnTheWay(val time: Long, val quantity: BigDecimal)

/** What the wallets together held of a coin at [time] (milliseconds), when one of them was read. */
internal class VaultReading(val time: Long, val quantity: BigDecimal)

/**
 * The coins of one kind that a portfolio's wallets hold and its records account for: they were withdrawn from its
 * exchanges to the wallets' own addresses, and what was paid for them is known from there. What else the wallets hold
 * has no known cost and is no part of this.
 *
 * The wallets are looked at together, so coins moved from one to another are still there; an address is taken to have
 * held before it was first read what it held then. When the wallets hold less than what came to them, the coins without
 * a known cost are taken to have left first, and only then these.
 */
internal class CoinVault(
    coin: String,
    wallets: List<OwnAddress>,
    private val coming: List<OnTheWay>,
    private val going: List<OnTheWay>,
) {
    /** [quantity] that came from the exchange [from] at [since]. */
    private class Lot(val from: ExchangeCount, val since: Long, var quantity: BigDecimal)

    private val lots = ArrayList<Lot>()

    /** What the wallets held each time an address of them was read, oldest first. */
    val readings: List<VaultReading> = readings(coin, wallets.filter { coin !in it.left })

    /** How much of the coin is here. */
    val quantity: BigDecimal get() = sum(lots.map { it.quantity })

    /** [quantity] came here from the exchange [from] at [time]. */
    fun take(quantity: BigDecimal, from: ExchangeCount, time: Long) {
        if (quantity.signum() > 0) lots += Lot(from, time, quantity)
    }

    /** [quantity] was deposited on an exchange from the wallets: how much of it was from here, and is no more. */
    fun give(quantity: BigDecimal): BigDecimal = sum(remove(quantity, lots).values)

    /**
     * [quantity] was deposited on an exchange at [time], and nobody says from where. It is from here as far as the
     * wallets are short of coins when they are read next, or were already when read last.
     */
    fun giveShort(quantity: BigDecimal, time: Long): BigDecimal {
        val reading = readings.firstOrNull { it.time >= time } ?: readings.lastOrNull() ?: return BigDecimal.ZERO
        val short = this.quantity + sum(coming, time, reading.time) - reading.quantity
        return if (short.signum() > 0) give(quantity.min(short)) else BigDecimal.ZERO
    }

    /**
     * The wallets were read ([reading]): the coins that should be here and are not, by the exchange they had come from,
     * are here no more. Coins withdrawn within the day before may not be here yet, and those that are back, or on an
     * exchange, within the day after were on their way. [small] tells how few are not worth looking for.
     */
    fun missing(reading: VaultReading, small: (BigDecimal) -> Boolean): Map<ExchangeCount, BigDecimal> {
        val due = lots.filter { it.since <= reading.time - DAY_MILLIS }
        val until = reading.time + DAY_MILLIS
        val there = readings.filter { it.time in reading.time..until }.maxOf { it.quantity }
        val gone = sum(due.map { it.quantity }) - there - sum(going, reading.time, until)
        return if (gone.signum() > 0 && !small(gone)) remove(gone, due) else emptyMap()
    }

    /** Takes [quantity], or all there is, out of [from], the oldest first; how much had come from each exchange. */
    private fun remove(quantity: BigDecimal, from: List<Lot>): Map<ExchangeCount, BigDecimal> {
        val taken = LinkedHashMap<ExchangeCount, BigDecimal>()
        var left = quantity
        for (lot in from) {
            val part = lot.quantity.min(left)
            if (part.signum() > 0) taken.merge(lot.from, part, BigDecimal::add)
            lot.quantity -= part
            left -= part
        }
        return taken
    }

    private companion object {
        /** A transfer is taken to be over within a day. */
        const val DAY_MILLIS = 24 * 60 * 60 * 1000L

        fun sum(parts: Collection<BigDecimal>): BigDecimal = parts.fold(BigDecimal.ZERO, BigDecimal::add)

        /** How much of [transfers] was told after [from], up to [to]. */
        fun sum(transfers: List<OnTheWay>, from: Long, to: Long): BigDecimal =
            sum(transfers.filter { it.time > from && it.time <= to }.map { it.quantity })

        fun readings(coin: String, wallets: List<OwnAddress>): List<VaultReading> {
            val told = wallets.map { wallet ->
                wallet.seen.sightings.mapNotNull { seen ->
                    seen.changed[coin]?.let { seen.at to BigDecimal.valueOf(it.quantity) }
                }
            }
            return wallets.flatMap { wallet -> wallet.seen.sightings.map { it.at } }.distinct().sorted().map { time ->
                VaultReading(time, sum(told.indices.map { held(told[it], wallets[it].seen, time) }))
            }
        }

        /** What an address held at [time], of the changes [told] of the coin there: before it was read, as then. */
        private fun held(told: List<Pair<Long, BigDecimal>>, seen: ExchangeHistory, time: Long): BigDecimal {
            val first = seen.sightings.first().at
            return told.lastOrNull { it.first <= maxOf(time, first) }?.second ?: BigDecimal.ZERO
        }
    }
}
