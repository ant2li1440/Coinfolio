package com.coinfolio.portfolio.data.unlocks

import com.coinfolio.portfolio.data.CoinGeckoClient
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What one coin costs in USD and how many of them circulate; null what no source tells. */
class UnlockFigures(val price: Double?, val supply: Double?)

/** The schedules ([base]) and the [figures] of their coins, by coin id. */
class UnlockState(val base: UnlockBase, val figures: Map<String, UnlockFigures> = emptyMap())

/** Where the schedules and the figures come from; each blocks and may throw an [IOException]. */
interface UnlockSources {
    /** The text of the base that came with the app. */
    fun own(): String

    /** The text of the base on Coinfolio's site, corrected there between versions of the app. */
    fun site(): String

    /** The prices and the circulating supply of the coins [ids]; null when nobody tells. */
    fun market(ids: Set<String>): CoinGeckoClient.MarketSnapshot?
}

/**
 * The published schedules of tokens to be unlocked: those that came with the app or, when the site's are not older,
 * those, kept in [kept]. The site is asked at most once a day and always for the whole base, and the sources of prices
 * always for all its coins: neither learns which of them the user has.
 */
class UnlockBook(
    private val sources: UnlockSources,
    private val kept: File,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val changing = MutableStateFlow(UnlockState(known()))
    val state: StateFlow<UnlockState> = changing
    private val turn = Mutex()
    private var siteTried = 0L
    private var priced = 0L

    /** The day the calendar begins with, by the phone's clock. */
    val today: LocalDate get() = Instant.ofEpochMilli(clock()).atZone(ZoneId.systemDefault()).toLocalDate()

    /** Whether [read] would ask for anything. */
    fun stale(): Boolean = siteDue() || pricesDue()

    /** Asks for what was not asked for lately; a failure leaves what is known. */
    suspend fun read() = turn.withLock {
        if (siteDue()) renew()
        if (pricesDue()) price()
    }

    /** Asks the site alone, for a reminder that is made with the app closed. */
    suspend fun renewBase() = turn.withLock { if (siteDue()) renew() }

    private suspend fun renew() {
        siteTried = clock()
        val base = withContext(io) {
            try {
                sources.site().let { text -> UnlockBaseText.read(text)?.also { keep(text) } }
            } catch (ignored: IOException) {
                null
            }
        }
        if (base != null && base.checked >= state.value.base.checked) {
            changing.value = UnlockState(base, state.value.figures)
        }
    }

    private fun keep(text: String) {
        kept.writeText(text)
        kept.setLastModified(clock())
    }

    private suspend fun price() {
        val ids = state.value.base.coins.mapTo(LinkedHashSet()) { it.id }
        val market = withContext(io) {
            try {
                sources.market(ids)
            } catch (ignored: IOException) {
                null
            }
        } ?: return
        priced = clock()
        val before = state.value
        // A coin the answer leaves out keeps what was known of it.
        val figures = ids.associateWith { id ->
            val old = before.figures[id]
            UnlockFigures(market.prices[id] ?: old?.price, market.supplies[id] ?: old?.supply)
        }
        changing.value = UnlockState(before.base, figures)
    }

    private fun siteDue() = old(kept.lastModified(), DAY) && old(siteTried, HOUR)

    private fun pricesDue() = old(priced, TEN_MINUTES)

    /** Whether [then] is at least [age] ago; a clock set back makes everything old. */
    private fun old(then: Long, age: Long) = clock() - then !in 0 until age

    private fun known(): UnlockBase {
        val own = runCatching { UnlockBaseText.read(sources.own()) }.getOrNull() ?: NONE
        val later = runCatching { UnlockBaseText.read(kept.readText()) }.getOrNull()
        return if (later != null && later.checked >= own.checked) later else own
    }

    companion object {
        /** Where the site keeps the base: site/data/unlocks.json of the repository. */
        const val SITE = "https://ant2li1440.github.io/Coinfolio/data/unlocks.json"

        /** The largest base read, in bytes. */
        const val MOST_BYTES = 512 * 1024
        private val NONE = UnlockBase(LocalDate.MIN, emptyList())
        private const val TEN_MINUTES = 600_000L
        private const val HOUR = 3_600_000L
        private const val DAY = 24 * HOUR
    }
}
