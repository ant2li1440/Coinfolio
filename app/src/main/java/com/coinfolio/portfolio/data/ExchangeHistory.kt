package com.coinfolio.portfolio.data

/** What an exchange was seen to hold of an asset: its [quantity], and its USD [price] then where one was told. */
class SeenBalance(val quantity: Double, val price: Double?)

/**
 * What a reading of an exchange's balances at [at] (milliseconds) showed that the reading before it had not: each
 * asset whose quantity [changed], with what there is of it now (nothing, for one that is gone). The first reading of
 * an exchange holds all it had.
 */
class Sighting(val at: Long, val changed: Map<String, SeenBalance>)

/**
 * Where the reading of an exchange's trades, or of its transfers, stands: the [cursor] to read on from, whether there
 * is [more] to read right away, when a reading last [caughtUp] with the exchange (milliseconds; 0 for never), and
 * whether it met something still [underWay], so that the exchange is soon asked again.
 */
class TradeReading(
    val cursor: String = "",
    val more: Boolean = false,
    val caughtUp: Long = 0,
    val underWay: Boolean = false,
) {
    /** Where it stands after a page that ended at [at] gave [cursor] and whether there is [more]. */
    fun after(cursor: String, more: Boolean, at: Long, underWay: Boolean = false) =
        TradeReading(cursor, more, if (more) caughtUp else at, underWay)
}

/**
 * What the app keeps of an exchange's past, as the exchange told it and not as the app understood it: its [trades],
 * each once, in the order they were read; how far their [reading] has come; the [sightings] of what the exchange
 * held, oldest first; when its balances were last read ([seenAt], milliseconds; 0 for never), which is when it
 * held what the sightings come to, though that reading showed no change; and its [transfers], the coins that came from
 * outside or left it, each once, with how far their own reading has come ([moving]). What these mean for a portfolio
 * (what was bought, for how much, what came from elsewhere) is worked out from them each time, so that a better rule
 * needs no change of what is kept.
 */
class ExchangeHistory(
    val trades: List<ExchangeTrade> = emptyList(),
    val reading: TradeReading = TradeReading(),
    val sightings: List<Sighting> = emptyList(),
    val seenAt: Long = 0,
    val transfers: List<ExchangeTransfer> = emptyList(),
    val moving: TradeReading = TradeReading(),
) {
    /** What the exchange held when last seen: each asset there was any of, and its quantity. */
    fun held(): Map<String, Double> {
        val held = LinkedHashMap<String, Double>()
        for (sighting in sightings) {
            for ((asset, balance) in sighting.changed) {
                if (balance.quantity > 0) held[asset] = balance.quantity else held.remove(asset)
            }
        }
        return held
    }

    /** Every asset the exchange was ever seen to hold. */
    fun assets(): Set<String> =
        sightings.flatMapTo(LinkedHashSet()) { s -> s.changed.filterValues { it.quantity > 0 }.keys }

    /**
     * This history after the exchange was seen at [at] to hold [balances]: with a sighting of what changed since the
     * last one, where anything did.
     */
    fun saw(at: Long, balances: List<Exchanges.Balance>): ExchangeHistory {
        val before = held()
        val now = balances.filter { it.quantity > 0 }.associateBy { it.asset }
        val changed = LinkedHashMap<String, SeenBalance>()
        for ((asset, balance) in now) {
            if (before[asset] != balance.quantity) changed[asset] = SeenBalance(balance.quantity, balance.price)
        }
        for (asset in before.keys) if (asset !in now) changed[asset] = SeenBalance(0.0, null)
        val seen = if (changed.isEmpty()) sightings else sightings + Sighting(at, changed)
        return ExchangeHistory(trades, reading, seen, at, transfers, moving)
    }

    /**
     * This history after a reading of trades that ended at [at] gave [page]: with the trades it had not, and the
     * reading moved on.
     */
    fun read(page: TradePage, at: Long): ExchangeHistory {
        val known = trades.mapTo(HashSet()) { it.id }
        val fresh = page.trades.filter { known.add(it.id) }
        return ExchangeHistory(
            trades + fresh, reading.after(page.cursor, page.more, at), sightings, seenAt, transfers, moving,
        )
    }

    /** This history after a reading of transfers that ended at [at] gave [page], as [read] is for trades. */
    fun moved(page: TransferPage, at: Long): ExchangeHistory {
        val known = transfers.mapTo(HashSet()) { it.id }
        val fresh = page.transfers.filter { known.add(it.id) }
        val after = moving.after(page.cursor, page.more, at, page.underWay)
        return ExchangeHistory(trades, reading, sightings, seenAt, transfers + fresh, after)
    }

    /**
     * Whether the exchange is to be asked for trades at [now]: a reading stopped half-way; or what the exchange holds
     * has changed since the last one caught up, and that was not a moment ago; or it was long ago.
     */
    fun wantsReading(now: Long): Boolean = wants(reading, now)

    /** Whether the exchange is to be asked for transfers at [now]: as for trades, and soon while one is under way. */
    fun wantsTransfers(now: Long): Boolean = wants(moving, now)

    private fun wants(reading: TradeReading, now: Long): Boolean {
        val since = now - reading.caughtUp
        val changed = (sightings.lastOrNull()?.at ?: 0) > reading.caughtUp
        return reading.more || since > RECHECK_MILLIS || (changed || reading.underWay) && since > REST_MILLIS
    }

    private companion object {
        /** A change of balances is looked into no sooner than this after the last reading: interest drips often. */
        const val REST_MILLIS = 10 * 60 * 1000L

        /** With no change seen, trades are still asked for this often: a trade may leave the balances as they were. */
        const val RECHECK_MILLIS = 6 * 60 * 60 * 1000L
    }
}
