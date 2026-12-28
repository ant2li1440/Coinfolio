package com.coinfolio.portfolio.data.wallets.moves

import com.coinfolio.portfolio.data.wallets.Coin
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.WalletHistories
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Tells the last transactions of an address ([MoveReader]; tests put their own in its place). */
interface MoveTeller {
    /** Whether the transactions of [address] can be asked for at all. */
    fun reads(address: FollowedAddress): Boolean

    /** What they changed there, the newest first. Blocks; an [IOException] when it cannot be said now. */
    fun read(address: FollowedAddress): List<WalletMove>
}

/** Knows of no transaction of any address: the app sees what changed by the balances alone. */
object SilentTeller : MoveTeller {
    override fun reads(address: FollowedAddress) = false

    override fun read(address: FollowedAddress): List<WalletMove> = emptyList()
}

/**
 * The last changes known at an address, the newest first: its transactions when they were [told] by its network, else
 * what the app saw of its balances. [failed] when the network was asked last and did not answer; [at] is when it was.
 */
class AddressMoves(val moves: List<WalletMove>, val told: Boolean, val failed: Boolean, val at: Long) {
    internal fun old() = AddressMoves(moves, told, failed, at = 0)
}

/**
 * The last changes at the followed addresses, for the pages of their wallets: asked for when such a page is shown, and
 * kept in memory alone, by the address itself. The [teller] says them where it can; elsewhere, and until a network that
 * does not answer does, they are what the readings of the balances showed ([histories]), of the coins [coin] knows by
 * their price ids.
 */
class WalletMoves(
    private val teller: MoveTeller,
    private val histories: WalletHistories?,
    private val coin: (String) -> Coin?,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val known = MutableStateFlow<Map<String, AddressMoves>>(emptyMap())
    private val readings = Mutex()

    /** What is known now, by address. */
    val state: StateFlow<Map<String, AddressMoves>> = known

    /** Whether something of [addresses] was not asked for yet, or longer than [STALE_MILLIS] ago. */
    fun stale(addresses: List<FollowedAddress>): Boolean = addresses.any(::stale)

    /**
     * Finds out what changed last at those of [addresses] it was not asked for lately, one after another. Cancelling
     * stops it, and what is found after that is not kept.
     */
    suspend fun read(addresses: List<FollowedAddress>) = readings.withLock {
        for (address in addresses.filter(::stale)) {
            val found = runInterruptible(io) { find(address) }
            known.update { it + (address.address to found) }
        }
    }

    /** The balances were read again: what changed is to be asked for again too. What is known is shown until then. */
    fun age() = known.update { all -> all.mapValues { (_, last) -> last.old() } }

    /** Forgets everything: another account signs in on this phone. */
    fun forgetAll() {
        known.value = emptyMap()
    }

    private fun stale(address: FollowedAddress): Boolean =
        known.value[address.address].let { it == null || clock() - it.at > STALE_MILLIS }

    private fun find(address: FollowedAddress): AddressMoves {
        if (!teller.reads(address)) return AddressMoves(seen(address), told = false, failed = false, at = clock())
        return try {
            AddressMoves(teller.read(address), told = true, failed = false, at = clock())
        } catch (ignored: IOException) {
            val before = known.value[address.address]?.takeIf { it.told }
            AddressMoves(before?.moves ?: seen(address), told = before != null, failed = true, at = clock())
        }
    }

    private fun seen(address: FollowedAddress): List<WalletMove> {
        val seen = histories?.of(address.id) ?: return emptyList()
        return seenMoves(seen, Network.of(address.kind).singleOrNull(), coin)
    }

    companion object {
        /** What was asked for this long ago is asked for again when the page is shown. */
        const val STALE_MILLIS = 5 * 60_000L
    }
}
