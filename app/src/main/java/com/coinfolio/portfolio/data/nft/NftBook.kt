package com.coinfolio.portfolio.data.nft

import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.WalletBook
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONException
import org.json.JSONObject

/** Where an item is shown: with the others, or apart, as one that looks like bait or that the user put away. */
enum class NftPlace { GALLERY, APART }

/** An item as it was found, and what makes it look like bait. */
class FoundNft(val item: Nft, val why: Set<NftSuspicion>)

/**
 * What an address was found to hold: [items], and whether there may be [more]. [failed] when its network was asked
 * last and did not answer: the items are then those found before. [at] is when it was asked.
 */
class AddressNfts(val items: List<FoundNft>, val more: Boolean, val failed: Boolean, val at: Long)

/** What is known now: what was [found], by the address's id, and where the user wants whole collections shown. */
data class NftsState(
    val found: Map<String, AddressNfts> = emptyMap(),
    val places: Map<String, NftPlace> = emptyMap(),
    val reading: Boolean = false,
) {
    /** Where [found] is shown: where the user put its collection, else apart when it looks like bait. */
    fun place(found: FoundNft): NftPlace =
        places[found.item.group] ?: if (found.why.isEmpty()) NftPlace.GALLERY else NftPlace.APART
}

/**
 * The collectibles of the followed addresses: asked of [source] when their page is shown and kept in memory alone.
 * Only where the user wants a collection shown is kept on this phone, in [store], which encrypts it.
 */
class NftBook(
    private val source: NftSource,
    private val store: WalletBook.Store,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val known by lazy { MutableStateFlow(NftsState(places = NftPlaces.decode(store.read()))) }
    private val readings = Mutex()

    /** Counts [forgetAll]s: what a reading started before finds is not kept. */
    @Volatile private var generation = 0

    val state: StateFlow<NftsState> get() = known

    /** Whether the network of [address] tells its collectibles. */
    fun reads(address: FollowedAddress): Boolean = source.reads(address)

    /** Whether something of [addresses] was not asked for yet, or longer than [STALE_MILLIS] ago. */
    fun stale(addresses: List<FollowedAddress>): Boolean = addresses.any(::stale)

    /**
     * Finds the items of those of [addresses] that were not asked for lately, or of all of them when asked [again];
     * the networks at the same time, the addresses of one after another. Cancelling stops it.
     */
    suspend fun read(addresses: List<FollowedAddress>, again: Boolean = false) = readings.withLock {
        val asked = addresses.filter { source.reads(it) && (again || stale(it)) }
        if (asked.isEmpty()) return@withLock
        val started = generation
        known.update { it.copy(reading = true) }
        try {
            coroutineScope {
                asked.groupBy { it.kind }.values.forEach { ofOne -> launch { readAll(ofOne, started) } }
            }
        } finally {
            known.update { it.copy(reading = false) }
        }
    }

    private suspend fun readAll(addresses: List<FollowedAddress>, started: Int) {
        for (address in addresses) {
            val found = runInterruptible(io) { find(address) }
            known.update { if (generation == started) it.copy(found = it.found + (address.id to found)) else it }
        }
    }

    /** Shows the collection [group] at [place] from now on, whatever its items look like. */
    fun put(group: String, place: NftPlace) {
        known.update { it.copy(places = it.places + (group to place)) }
        store.write(NftPlaces.encode(known.value.places))
    }

    /** Forgets everything: another account signs in on this phone. */
    fun forgetAll() {
        generation++
        val kept = known.value.places.isNotEmpty()
        known.value = NftsState()
        if (kept) store.write(NftPlaces.encode(emptyMap()))
    }

    private fun stale(address: FollowedAddress): Boolean =
        source.reads(address) && known.value.found[address.id].let { it == null || clock() - it.at > STALE_MILLIS }

    private fun find(address: FollowedAddress): AddressNfts = try {
        val finds = source.read(address)
        AddressNfts(finds.items.map { FoundNft(it, NftJudge.suspicions(it)) }, finds.more, failed = false, clock())
    } catch (ignored: IOException) {
        val before = known.value.found[address.id]
        AddressNfts(before?.items.orEmpty(), before?.more ?: false, failed = true, clock())
    }

    companion object {
        /** What was asked for this long ago is asked for again when the page is shown. */
        const val STALE_MILLIS = 30 * 60_000L
    }
}

/** The text the user's places are kept as, version 1: `{"version":1,"places":{"<group>":"APART"…}}`. */
internal object NftPlaces {
    private const val VERSION = 1

    fun encode(places: Map<String, NftPlace>): String = JSONObject().put("version", VERSION)
        .put("places", JSONObject(places.mapValues { (_, place) -> place.name })).toString()

    /** The places written as [text]; none for no text or one that cannot be read: the user can choose again. */
    fun decode(text: String?): Map<String, NftPlace> = try {
        val json = JSONObject(text.orEmpty())
        if (json.getInt("version") != VERSION) throw JSONException("Version ${json.get("version")}")
        val places = json.getJSONObject("places")
        places.keys().asSequence().mapNotNull { group ->
            NftPlace.entries.firstOrNull { it.name == places.textAt(group) }?.let { group to it }
        }.toMap()
    } catch (ignored: JSONException) {
        emptyMap()
    }
}
