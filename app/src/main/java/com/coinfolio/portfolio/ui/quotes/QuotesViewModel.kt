package com.coinfolio.portfolio.ui.quotes

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.data.PriceSource
import com.coinfolio.portfolio.data.QuoteFetch
import com.coinfolio.portfolio.data.QuotesRepository
import com.coinfolio.portfolio.domain.QuoteRefreshPolicy
import com.coinfolio.portfolio.ui.UiText
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import java.util.function.LongSupplier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The quotes on screen: coin prices and market ranks with the time of the last successful
 * refresh ([time], epoch ms; 0 before any), whether a refresh is running and its error, said by the screen.
 * [sources] and [quotedAt] say where each price came from and when it was quoted (epoch ms), for the
 * coins whose source said so. [kept] are the coins the last refresh did not price: their earlier prices stay on
 * screen, each with when it was fetched (epoch ms), so the screen can say how old they are.
 */
data class QuoteState(
    val prices: Map<String, Double> = emptyMap(),
    val ranks: Map<String, Int> = emptyMap(),
    val time: Long = 0,
    val busy: Boolean = false,
    val error: UiText? = null,
    val sources: Map<String, PriceSource> = emptyMap(),
    val quotedAt: Map<String, Long> = emptyMap(),
    val kept: Map<String, Long> = emptyMap(),
)

/**
 * Coin prices for the whole app: the device cache, refreshes by the user's interval
 * ([QuoteRefreshPolicy]) and the timer for the next one, on coroutines instead of a Handler.
 * The activity decides when a refresh may run (in the foreground, with the ledger loaded) and
 * what follows it (history, the missing-coins message); the prices themselves live here.
 */
class QuotesViewModel(
    private val repository: QuotesRepository,
    /** Automatic refresh and its interval in minutes, as saved in the settings. */
    var auto: Boolean,
    var minutes: Int,
    private val elapsed: LongSupplier = LongSupplier { SystemClock.elapsedRealtime() },
    private val wall: LongSupplier = LongSupplier { System.currentTimeMillis() },
) : ViewModel() {
    private val mutable = MutableStateFlow(QuoteState())
    val state: StateFlow<QuoteState> = mutable.asStateFlow()

    val prices: Map<String, Double> get() = mutable.value.prices
    val ranks: Map<String, Int> get() = mutable.value.ranks
    val sources: Map<String, PriceSource> get() = mutable.value.sources
    val quotedAt: Map<String, Long> get() = mutable.value.quotedAt
    val kept: Map<String, Long> get() = mutable.value.kept
    val time: Long get() = mutable.value.time
    val busy: Boolean get() = mutable.value.busy
    val error: UiText? get() = mutable.value.error

    /** The cache is being read: a refresh waits for it, so a fresh answer is not overwritten. */
    var cachePending = false
        private set
    private var lastAttempt = -1L
    private var lastIds: Set<String> = emptySet()
    private var timer: Job? = null
    private var work: Job? = null

    /** A new account starts without the previous one's attempts; the prices stay. */
    fun forgetAttempts() {
        cachePending = false
        lastAttempt = -1
        lastIds = emptySet()
    }

    /**
     * Replaces the prices and ranks, as of [time], with where and when each price was quoted and which of them
     * are [kept] from earlier refreshes (each only for coins with a price); the test fixtures seed them this way
     * too.
     */
    @JvmOverloads
    @Suppress("LongParameterList") // what is known of the prices, each part as its source gave it
    fun replace(
        prices: Map<String, Double>,
        ranks: Map<String, Int>,
        time: Long,
        sources: Map<String, PriceSource> = emptyMap(),
        quotedAt: Map<String, Long> = emptyMap(),
        kept: Map<String, Long> = emptyMap(),
    ) {
        mutable.update {
            it.copy(prices = LinkedHashMap(prices), ranks = LinkedHashMap(ranks), time = time,
                sources = LinkedHashMap(sources.filterKeys(prices::containsKey)),
                quotedAt = LinkedHashMap(quotedAt.filterKeys(prices::containsKey)),
                kept = LinkedHashMap(kept.filterKeys(prices::containsKey)))
        }
    }

    /** A refresh is no longer running. */
    fun markIdle() {
        mutable.update { it.copy(busy = false) }
    }

    fun setError(message: UiText?) {
        mutable.update { it.copy(error = message) }
    }

    /**
     * Reads the device cache when nothing was loaded yet. [done] runs on the main thread with
     * true when the cached prices were taken, unless [stillWanted] says the request is stale.
     */
    fun loadCache(stillWanted: BooleanSupplier, done: Consumer<Boolean>) {
        cachePending = true
        work = viewModelScope.launch {
            val saved = repository.loadCache()
            if (!stillWanted.asBoolean) return@launch
            var taken = false
            if (saved != null && time <= 0 && saved.prices.isNotEmpty()) {
                replace(saved.prices, saved.ranks, saved.time, saved.sources, saved.quotedAt, saved.kept)
                taken = true
            }
            cachePending = false
            done.accept(taken)
        }
    }

    /** Runs [tick] after [delayMs] (at least a second) while the automatic refresh is on. */
    fun schedule(delayMs: Long, tick: Runnable) {
        timer?.cancel()
        timer = if (!auto) null else viewModelScope.launch {
            delay(maxOf(1000, delayMs))
            tick.run()
        }
    }

    /** Runs [tick] on the next main-thread turn, as returning to the app does. */
    fun tickSoon(tick: Runnable) {
        timer?.cancel()
        timer = viewModelScope.launch(Dispatchers.Main) { tick.run() }
    }

    fun stopTimer() {
        timer?.cancel()
        timer = null
    }

    /**
     * Fetches [ids] when the user asked ([manual]) or the interval has passed; otherwise only
     * plans the next [tick]. [done] gets the answer on the main thread. Returns true when a
     * fetch started.
     */
    fun refresh(manual: Boolean, ids: Set<String>, tick: Runnable, done: Consumer<QuoteFetch>): Boolean {
        if (busy || cachePending || ids.isEmpty()) return false
        val now = elapsed.asLong
        val clock = wall.asLong
        val since = if (ids == lastIds && lastAttempt >= 0) now - lastAttempt else Long.MAX_VALUE
        // A kept price is not a fresh one: its coin is asked for again as one without a price would be.
        val covered = (prices.keys - kept.keys).containsAll(ids)
        if (!QuoteRefreshPolicy.shouldFetch(manual, auto, covered, clock, time, minutes, since)) {
            schedule(maxOf(QuoteRefreshPolicy.remaining(clock, time, minutes), minutes * 60_000L - since), tick)
            return false
        }
        schedule(minutes * 60_000L, tick)
        lastAttempt = now
        lastIds = ids
        mutable.update { it.copy(busy = true) }
        work = viewModelScope.launch { done.accept(repository.fetch(ids)) }
        return true
    }

    /**
     * Takes a finished refresh: its error (or «no fresh quotes» for an empty answer) and, when
     * it priced anything, the new prices as of now with their sources and quote times, also saved
     * to the device cache. A coin that was asked for and not priced this time keeps the price it had ([Kept]):
     * a source that fails for a while (a rate limit, no connection) does not take the portfolio's value off the
     * screen. Returns true when the prices or ranks changed.
     */
    fun apply(result: QuoteFetch): Boolean {
        val loaded = result.snapshot
        var problem: UiText? = result.failure?.let { UiText.Made(it) }
        if (loaded != null && loaded.prices.isEmpty()) problem = UiText.Resource(R.string.no_fresh_quotes)
        setError(problem)
        if (loaded == null || loaded.prices.isEmpty()) return false
        val before = mutable.value
        val old = Kept.of(before, lastIds - loaded.prices.keys)
        val merged = loaded.prices + old.prices
        // Without the main source's answer there are no new ranks: the coins keep the ones they had.
        val ranksBefore = if (loaded.ranks.isEmpty()) before.ranks.filterKeys(merged::containsKey) else old.ranks
        val ranks = ranksBefore + loaded.ranks
        val changed = before.prices != merged || before.ranks != ranks
        val at = wall.asLong
        val sources = old.sources + loaded.sources
        val quotedAt = old.quotedAt + loaded.quotedAt
        replace(merged, ranks, at, sources, quotedAt, old.since)
        repository.saveCache(merged, ranks, at, sources, quotedAt, old.since)
        return changed
    }

    /**
     * What stays of the prices on screen for coins a refresh did not price: the price, rank and source each had,
     * and [since]: when that price was fetched (the first refresh that kept it remembers the time of the one
     * before). A price whose source gave it no quote time is given the time it was fetched as one, so the coin's
     * page says how old it is.
     */
    private class Kept(
        val prices: Map<String, Double>,
        val ranks: Map<String, Int>,
        val sources: Map<String, PriceSource>,
        val quotedAt: Map<String, Long>,
        val since: Map<String, Long>,
    ) {
        companion object {
            fun of(before: QuoteState, unpriced: Set<String>): Kept {
                val prices = before.prices.filterKeys(unpriced::contains)
                val since = prices.keys.associateWith { before.kept[it] ?: before.time }
                return Kept(prices, before.ranks.filterKeys(prices::containsKey),
                    before.sources.filterKeys(prices::containsKey),
                    since + before.quotedAt.filterKeys(prices::containsKey), since)
            }
        }
    }

    /**
     * The activity is going away: its timer, refresh and cache read stop with it, and the next
     * activity decides afresh, as after a restart. The prices stay.
     */
    fun detach() {
        stopTimer()
        work?.cancel()
        work = null
        markIdle()
        forgetAttempts()
    }

    companion object {
        @JvmStatic fun factory(repository: QuotesRepository, auto: Boolean, minutes: Int): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    QuotesViewModel(repository, auto, minutes) as T
            }
    }
}
