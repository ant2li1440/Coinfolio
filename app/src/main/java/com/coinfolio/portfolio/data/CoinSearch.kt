package com.coinfolio.portfolio.data

import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.coinfolio.portfolio.domain.Portfolio
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.function.BiConsumer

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

    /** [done] gets the coins found and null, or null and the reason the search failed. */
    fun searchIn(owner: LifecycleOwner, term: String, done: BiConsumer<List<Portfolio.Asset>?, String?>): Job =
        owner.lifecycleScope.launch {
            val found = try {
                search(term)
            } catch (e: IOException) {
                done.accept(null, e.message)
                return@launch
            }
            done.accept(found, null)
        }
}
