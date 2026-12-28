package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.PriceChain
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Reads a followed address on its networks; [AddressReader] in the app. Blocks. */
fun interface AddressSource {
    fun read(address: FollowedAddress): AddressReading
}

/** The US-dollar prices of coins by price id; [PriceChain] over the app's price providers in the app. Blocks. */
fun interface WalletPricing {
    fun prices(ids: Set<String>): PriceChain.Answer
}

/**
 * The followed [addresses], what each showed when last read ([readings], by address id), the [prices] of their coins,
 * whether a refresh is [refreshing], and why the prices of the last refresh could not be fetched ([priceFailure]).
 */
data class WalletsState(
    val addresses: List<FollowedAddress> = emptyList(),
    val readings: Map<String, AddressReading> = emptyMap(),
    val prices: WalletPrices? = null,
    val refreshing: Boolean = false,
    val priceFailure: String? = null,
)

/**
 * The followed addresses as the screen sees them: what is in [book], and a refresh that reads every address in turn,
 * then fetches the prices of the coins they hold. Prices are kept in [priceStore], on this phone only. Signing out
 * ([forgetAll]) forgets the addresses and prices, and what a refresh started before brings back is dropped.
 */
class WalletRepository(
    private val book: WalletBook,
    private val priceStore: WalletBook.Store,
    private val source: AddressSource,
    private val pricing: WalletPricing,
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val lock = Any()
    private val refreshes = Mutex()

    /** Counts [forgetAll]s: a refresh keeps nothing once the count has moved since it started. */
    private var generation = 0
    private var prices: WalletPrices? = WalletPrices.decode(priceStore.read())
    private val mutable = MutableStateFlow(WalletsState())

    init {
        publish()
    }

    /** What the screen shows; changes after each address read and after the prices. */
    val state: StateFlow<WalletsState> = mutable

    /** Follows [typed] under [name] as an address of [wallet] on the network [told], as [WalletBook.follow]. */
    fun follow(
        typed: String,
        name: String,
        wallet: Wallet = Wallet.OTHER,
        told: AddressKind? = null,
    ): WalletBook.Follow = book.follow(typed, name, wallet, told).also { publish() }

    /** Renames the address [id], as [WalletBook.rename]. */
    fun rename(id: String, name: String): Boolean = book.rename(id, name).also { publish() }

    /** Marks the address [id] as an address of [wallet], as [WalletBook.mark]. */
    fun mark(id: String, wallet: Wallet): Boolean = book.mark(id, wallet).also { publish() }

    /** Stops following the address [id]. */
    fun forget(id: String) {
        book.forget(id)
        publish()
    }

    /** Forgets every address and the prices: another account signs in on this phone. */
    fun forgetAll() {
        synchronized(lock) {
            generation++
            book.forgetAll()
            prices = null
            priceStore.write("")
        }
        mutable.value = WalletsState()
    }

    /**
     * Reads every followed address, one after another, then the prices of the coins they hold. One refresh runs at a
     * time; a second waits for the first. Cancelling stops it, and signing out does before the next address: the
     * addresses of an account signed out of are not sent to any node any more.
     */
    suspend fun refresh() = refreshes.withLock {
        val started = synchronized(lock) { generation }
        mutable.update { it.copy(refreshing = true, priceFailure = null) }
        try {
            withContext(io) {
                for (address in book.addresses()) {
                    ensureActive()
                    if (signedOutSince(started)) return@withContext
                    val reading = runInterruptible { source.read(address) }
                    synchronized(lock) { if (generation == started) book.keep(address, reading) }
                    publish()
                }
                ensureActive()
                price(started)
            }
        } finally {
            publish()
            mutable.update { it.copy(refreshing = false) }
        }
    }

    /** Whether [forgetAll] ran since the refresh that started at [started]: nothing more of it is read or kept. */
    private fun signedOutSince(started: Int) = synchronized(lock) { generation != started }

    /**
     * Fetches the prices of the coins held now, unless none is held. After a sign-out none is: the book has no readings
     * until the next refresh, so nothing is asked for the coins of an account signed out of.
     */
    private fun price(started: Int) {
        val ids = synchronized(lock) {
            book.addresses().mapNotNull { book.reading(it.id) }
                .flatMap { it.networks }
                .flatMap { it.held.filter { holding -> holding.amount.signum() > 0 } }
                .map { it.coin.priceId }
                .toSet()
        }
        if (ids.isEmpty()) return
        val answer = pricing.prices(ids)
        synchronized(lock) {
            if (generation != started) return
            answer.snapshot?.let { snapshot ->
                val fetched = WalletPrices(clock(), snapshot.prices.filterKeys { it in ids })
                prices = fetched
                priceStore.write(WalletPrices.encode(fetched))
            }
        }
        mutable.update { it.copy(priceFailure = answer.failure) }
    }

    private fun publish() {
        val shown = synchronized(lock) {
            val addresses = book.addresses()
            val readings = addresses.mapNotNull { a -> book.reading(a.id)?.let { a.id to it } }.toMap()
            Triple(addresses, readings, prices)
        }
        mutable.update { it.copy(addresses = shown.first, readings = shown.second, prices = shown.third) }
    }
}
