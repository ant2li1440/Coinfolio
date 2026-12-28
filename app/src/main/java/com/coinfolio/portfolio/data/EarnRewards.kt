package com.coinfolio.portfolio.data

import android.content.Context
import com.coinfolio.portfolio.data.Exchanges.ExchangeException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONException

/** [amount] of [asset] that an earn product brought at [at]. */
class PaidReward(val at: Long, val asset: String, val amount: Double) {
    internal val counts: Boolean get() = at > 0 && asset.isNotEmpty() && amount > 0 && amount.isFinite()
}

/** What an earn product brought, the newest first; not [whole] when there was more than the app asks for. */
class PaidRewards(val rewards: List<PaidReward>, val whole: Boolean = true)

/** The earn product [source] of an exchange that tells its rewards one by one, those from a moment to another. */
internal class RewardSource(val source: String, val ask: (from: Long, to: Long) -> PaidRewards)

/**
 * What an exchange told of its rewards at [at]: those [paid] since [from], the newest first, and the products that did
 * not answer ([silent]). When the last were too many to be read at once, [from] is the first moment none is missing of.
 */
class RewardReading(val paid: List<PaidReward>, val from: Long, val silent: List<String>, val at: Long)

/**
 * The rewards of the last [DAYS] days on the exchanges, for the page that lists them: asked for when it is shown, as it
 * takes many requests, and kept in memory alone. [sources] are the products of an exchange, by the key on this phone.
 */
class RewardBook internal constructor(
    private val sources: (String) -> List<RewardSource>,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val known = MutableStateFlow<Map<String, RewardReading>>(emptyMap())
    private val readings = Mutex()

    /** Counts how many times each exchange was forgotten. */
    private val forgotten = ConcurrentHashMap<String, Int>()

    /** What is known now, by exchange. */
    val state: StateFlow<Map<String, RewardReading>> = known

    /** Whether one of [exchanges] was not asked yet, or longer than [STALE_MILLIS] ago. */
    fun stale(exchanges: List<String>): Boolean = exchanges.any(::stale)

    private fun stale(exchange: String): Boolean =
        known.value[exchange].let { it == null || clock() - it.at > STALE_MILLIS }

    /**
     * Asks those of [exchanges] it is time to ask, one after another. What a cancelled reading finds is not kept, nor
     * what one finds of an exchange forgotten meanwhile: it was asked by the key that is gone.
     */
    suspend fun read(exchanges: List<String>) = readings.withLock {
        for (exchange in exchanges.filter(::stale)) {
            val started = forgotten[exchange]
            val found = runInterruptible(io) { ask(exchange) }
            known.update { if (forgotten[exchange] == started) it + (exchange to found) else it }
        }
    }

    /** [exchange] is to be asked again; what is known of it is shown until then. */
    fun again(exchanges: List<String>) = known.update { all ->
        all.mapValues { (exchange, last) ->
            if (exchange in exchanges) RewardReading(last.paid, last.from, last.silent, at = 0) else last
        }
    }

    /** Forgets [exchange]: it was disconnected, and may be connected again by a key of another account. */
    fun forget(exchange: String) {
        forgotten.merge(exchange, 1, Int::plus)
        known.update { it - exchange }
    }

    fun forgetAll() {
        known.value = emptyMap()
    }

    private fun ask(exchange: String): RewardReading {
        val now = clock()
        val since = now - DAYS * DAY_MILLIS
        val asked = sources(exchange).map { it.source to told(it, since, now) }
        val cut = asked.mapNotNull { it.second }.filter { !it.whole }
            .mapNotNull { told -> told.rewards.minOfOrNull { it.at } }.maxOrNull()
        val from = maxOf(since, cut ?: since)
        val paid = asked.flatMap { it.second?.rewards.orEmpty() }.filter { it.counts && it.at in from..now }
        val silent = asked.filter { it.second == null }.map { it.first }
        return RewardReading(paid.sortedByDescending { it.at }, from, silent, now)
    }

    private fun told(source: RewardSource, since: Long, now: Long): PaidRewards? = try {
        source.ask(since, now)
    } catch (ignored: ExchangeException) {
        null
    } catch (ignored: JSONException) {
        null
    }

    companion object {
        /** How many days back the rewards are asked for: OKX tells of no more. */
        const val DAYS = 30
        const val STALE_MILLIS = 10 * 60_000L
        private const val DAY_MILLIS = 24 * 60 * 60_000L

        /** The exchanges that tell their rewards one by one. */
        private val TELLING = setOf(Exchanges.BINANCE, Exchanges.OKX, Exchanges.BYBIT)

        /** Whether [exchange] tells its rewards one by one; the others tell sums alone, or nothing. */
        fun tells(exchange: String): Boolean = exchange in TELLING

        /** The rewards by the keys kept on this phone. */
        fun live(c: Context) = RewardBook({ exchange ->
            ExchangeKeys.load(c, exchange)?.let { Exchanges.client(exchange, it).rewards() }.orEmpty()
        })
    }
}
