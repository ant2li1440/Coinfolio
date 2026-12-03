package com.coinfolio.portfolio.data

import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.coinfolio.portfolio.domain.Portfolio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where ledger snapshots come from: the cloud in the app, a fake in tests. */
interface LedgerSource {
    fun start(observer: CloudRepository.Observer)
    fun stop()
}

/**
 * One kind of record as the cloud last reported it. [revision] grows with every snapshot,
 * so a snapshot that only changes sync flags is still seen as one.
 */
data class LedgerSection<T>(
    val rows: List<T> = emptyList(),
    val loaded: Boolean = false,
    val fromCache: Boolean = true,
    val pendingWrites: Boolean = false,
    val error: String? = null,
    val revision: Int = 0,
) {
    internal fun data(next: List<T>, cached: Boolean, pending: Boolean) =
        LedgerSection(next, true, cached, pending, null, revision + 1)
}

/** Everything the open portfolio holds, for one account and portfolio. */
data class LedgerState(
    val uid: String,
    /** Null is the main portfolio. */
    val book: String?,
    val purchases: LedgerSection<Portfolio.Purchase> = LedgerSection(),
    val assets: LedgerSection<Portfolio.Asset> = LedgerSection(),
    val operations: LedgerSection<Portfolio.BalanceOperation> = LedgerSection(),
    val otherAssets: List<Portfolio.OtherAsset> = emptyList(),
    /** The extra portfolios; null until the first list arrives. */
    val books: List<CloudRepository.Book>? = null,
    val booksFromCache: Boolean = true,
) {
    /** Purchases, coins and balance operations have all arrived at least once. */
    val ready: Boolean get() = purchases.loaded && assets.loaded && operations.loaded
}

/**
 * The ledger of one portfolio as a [StateFlow]. Writes still go to [CloudRepository]
 * directly; this class only turns its snapshots into state that screens can observe.
 */
class LedgerRepository(uid: String, book: String?, private val source: LedgerSource) {
    private val mutable = MutableStateFlow(LedgerState(uid, book))
    val state: StateFlow<LedgerState> = mutable.asStateFlow()

    private val observer = object : CloudRepository.Observer {
        override fun onData(purchases: List<Portfolio.Purchase>, fromCache: Boolean, pendingWrites: Boolean) =
            mutable.update { it.copy(purchases = it.purchases.data(purchases, fromCache, pendingWrites)) }

        override fun onError(message: String?) =
            mutable.update { it.copy(purchases = it.purchases.copy(error = message)) }

        override fun onAssets(assets: List<Portfolio.Asset>, fromCache: Boolean, pendingWrites: Boolean) =
            mutable.update { it.copy(assets = it.assets.data(assets, fromCache, pendingWrites)) }

        override fun onAssetsError(message: String?) =
            mutable.update { it.copy(assets = it.assets.copy(error = message)) }

        override fun onBalanceOperations(operations: List<Portfolio.BalanceOperation>, fromCache: Boolean,
                                         pendingWrites: Boolean) =
            mutable.update { it.copy(operations = it.operations.data(operations, fromCache, pendingWrites)) }

        override fun onBalanceOperationsError(message: String?) =
            mutable.update { it.copy(operations = it.operations.copy(error = message)) }

        override fun onOtherAssets(assets: List<Portfolio.OtherAsset>, fromCache: Boolean, pendingWrites: Boolean) =
            mutable.update { it.copy(otherAssets = assets) }

        override fun onBooks(books: List<CloudRepository.Book>, fromCache: Boolean) =
            mutable.update { it.copy(books = books, booksFromCache = fromCache) }
    }

    fun start() = source.start(observer)

    fun stop() = source.stop()

    /** Called with the previous and the new state on the main thread while [owner] exists. */
    fun interface Listener { fun changed(previous: LedgerState, next: LedgerState) }

    /** Delivers every change after the current state; cancel the job to stop. */
    fun observe(owner: LifecycleOwner, listener: Listener): Job =
        owner.lifecycleScope.launch(Dispatchers.Main.immediate) {
            var previous = state.value
            state.collect { next ->
                if (next !== previous) {
                    val was = previous
                    previous = next
                    listener.changed(was, next)
                }
            }
        }
}
