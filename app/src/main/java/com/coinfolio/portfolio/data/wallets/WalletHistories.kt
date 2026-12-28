package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.ExchangeHistory
import com.coinfolio.portfolio.data.ExchangeHistoryStore
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.Sighting
import java.io.File
import java.io.IOException
import java.math.BigDecimal

/**
 * What each followed address was seen to hold, reading after reading: how much of each coin, by its CoinGecko id, all
 * the networks of the address together. It is kept as an exchange's sightings are ([ExchangeHistory]), on this phone
 * only, in a file of the address in [directory] named by its id; the address itself is not in it. [WalletBook] adds to
 * it and forgets it with the address.
 */
class WalletHistories(private val directory: File) {
    /** Held while a file is read or written: a reading while another is written would spoil what is written. */
    private val lock = Any()

    private fun store(id: String) = ExchangeHistoryStore(directory, id)

    /** What the followed address [id] was seen to hold; no sighting until it was read whole once. */
    fun of(id: String): ExchangeHistory = synchronized(lock) { store(id).read() }

    /**
     * Keeps what [reading] showed at the address [id]: when it is not what was there when last seen, and otherwise once
     * a day, which tells that what was missing then is missing still. A reading without the answer of some network says
     * nothing: the coins may be there. True when something more is kept.
     */
    fun saw(id: String, reading: AddressReading): Boolean {
        val held = held(reading) ?: return false
        synchronized(lock) {
            val history = of(id)
            val last = history.sightings.lastOrNull()?.at
            val next = history.saw(reading.at, held)
            val still = last == null || reading.at - last >= DAILY_MILLIS
            return when {
                next.sightings.size > history.sightings.size -> write(id, next)
                still -> write(id, ExchangeHistory(sightings = next.sightings + Sighting(reading.at, emptyMap()),
                    seenAt = reading.at))
                else -> false
            }
        }
    }

    /** Keeps nothing of the address [id] from now on. */
    fun forget(id: String) = synchronized(lock) { store(id).delete() }

    /** Keeps nothing of any address from now on. */
    fun forgetAll() {
        synchronized(lock) { directory.listFiles().orEmpty().forEach { it.delete() } }
    }

    /** False with no room on the phone: what was kept stays then, and the next reading is kept when there is. */
    private fun write(id: String, history: ExchangeHistory): Boolean = try {
        store(id).write(history)
        true
    } catch (ignored: IOException) {
        false
    }

    /** How much of each coin [reading] shows, or null when some network has not answered for long, or ever. */
    private fun held(reading: AddressReading): List<Exchanges.Balance>? {
        val whole = reading.networks.all { network ->
            val coins = if (network is NetworkReading.Failed) network.last?.at ?: 0 else reading.at
            val stakes = network.stakes?.takeIf { it.failure != null }?.at ?: reading.at
            reading.at - minOf(coins, stakes) <= RECENT_MILLIS
        }
        if (!whole) return null
        return reading.networks.flatMap { it.held }.groupBy { it.coin.priceId }.map { (coin, holdings) ->
            val quantity = holdings.fold(BigDecimal.ZERO) { sum, holding -> sum + holding.amount }
            Exchanges.Balance(coin, quantity.toDouble(), null)
        }
    }

    private companion object {
        const val HOUR_MILLIS = 60 * 60 * 1000L

        /** The wallets are read every six hours: an address with no change is kept so from one day to the next. */
        const val DAILY_MILLIS = 20 * HOUR_MILLIS

        /** What a network said this long ago still counts when it does not answer now. */
        const val RECENT_MILLIS = 12 * HOUR_MILLIS
    }
}
