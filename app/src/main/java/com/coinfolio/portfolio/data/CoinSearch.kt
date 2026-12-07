package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.domain.Portfolio
import java.io.IOException
import java.util.function.BiConsumer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Finds coins by name or ticker; blocks and may throw [IOException]. The tests use fakes. */
fun interface CoinFinder {
    @Throws(IOException::class)
    fun search(term: String): List<Portfolio.Asset>
}

/** The coin search of the add-coin dialog, run off the main thread. */
class CoinSearch(
    private val finder: CoinFinder = CoinFinder { CoinGeckoClient.search(it) },
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /** The coins found, in the source's order. */
    suspend fun search(term: String): List<Portfolio.Asset> = withContext(io) { finder.search(term) }

    /**
     * [done] gets the coins found and null, or null and the reason the search failed, on [scope]'s thread;
     * when [scope] is cancelled first, it gets nothing.
     */
    fun searchIn(scope: CoroutineScope, term: String, done: BiConsumer<List<Portfolio.Asset>?, String?>): Job =
        scope.launch {
            val found = try {
                search(term)
            } catch (e: IOException) {
                done.accept(null, e.message)
                return@launch
            }
            done.accept(found, null)
        }
}
