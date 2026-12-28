package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.ExchangeChanges

/**
 * A public address the user follows, under the [name] they gave it (possibly empty): one of the connected wallet
 * [owner] ([ConnectedWallet.id]).
 */
data class FollowedAddress(
    val id: String,
    val name: String,
    val address: String,
    val kind: AddressKind,
    val owner: String,
) {
    /** Whether [address] is the public key of a whole account and not a single address. */
    val isAccount: Boolean get() = AccountKey.looks(address)
}

/** What one network showed for an address. */
sealed interface NetworkReading {
    val network: Network

    /**
     * What the address holds on the network as last known: read now, or before the node failed; what it staked there
     * included.
     */
    val held: List<Holding>

    /** What the address staked on the network, as last known; null when nothing is known to be staked. */
    val stakes: StakeReading?

    /** Of an account ([AccountKey]), its addresses that were ever paid to, as last known; of an address, none. */
    val used: List<String>

    /**
     * The [holdings] the network's node gave, and how many other tokens ([unlisted]) it found that the app does not
     * know: they have no reliable price, and many are sent unasked to advertise a fraud.
     */
    data class Read(
        override val network: Network,
        val holdings: List<Holding>,
        val unlisted: Int = 0,
        override val used: List<String> = emptyList(),
        override val stakes: StakeReading? = null,
    ) : NetworkReading {
        override val held: List<Holding> get() = holdings.with(stakes, network)
    }

    /**
     * The node could not be read, for the reason in [message]; [last] is what it gave the last time it could, null if
     * it never did. A node that fails says nothing of the coins, so what was known of them stays.
     */
    data class Failed(override val network: Network, val message: String, val last: LastRead? = null) :
        NetworkReading {
        override val held: List<Holding> get() = last?.holdings.orEmpty().with(stakes, network)
        override val stakes: StakeReading? get() = last?.stakes
        override val used: List<String> get() = last?.used.orEmpty()
    }
}

/**
 * The [holdings] a network's node gave at [at] (milliseconds since 1970), before it failed, what was [used], and what
 * was staked ([stakes]).
 */
data class LastRead(
    val at: Long,
    val holdings: List<Holding>,
    val used: List<String> = emptyList(),
    val stakes: StakeReading? = null,
)

/** What the networks of an address showed when it was last read, at [at] (milliseconds since 1970). */
data class AddressReading(val at: Long, val networks: List<NetworkReading>) {
    /**
     * This reading with what [before], the reading before it, knew of each network that failed now: its node's last
     * answer, read by [before] or kept by it already. So with the stakes that could not be read of a network that
     * answered otherwise.
     */
    fun after(before: AddressReading?): AddressReading {
        if (before == null) return this
        return copy(
            networks = networks.map { now ->
                when (now) {
                    is NetworkReading.Failed ->
                        if (now.last == null) now.copy(last = before.last(now.network)) else now
                    is NetworkReading.Read -> if (now.stakes?.failure == null) now else now.staked(before)
                }
            },
        )
    }

    private fun NetworkReading.Read.staked(before: AddressReading): NetworkReading.Read {
        val last = before.last(network) ?: return this
        return copy(stakes = stakes?.after(last.stakes, last.at))
    }

    /** Whether [address] is one of this account's addresses that were ever paid to. */
    fun uses(address: String): Boolean = networks.any { address in it.used }

    /** What [network]'s node gave when it last answered, up to this reading; null if it never did. */
    private fun last(network: Network): LastRead? = when (val then = networks.firstOrNull { it.network == network }) {
        null -> null
        is NetworkReading.Read -> LastRead(at, then.holdings, then.used, then.stakes)
        is NetworkReading.Failed -> then.last
    }
}

/**
 * The wallets connected on this phone, the public addresses followed of each and what each address showed when last
 * read. A wallet is there as long as an address of it is. Kept only on this phone, as one text in [store] (never in the
 * cloud), and forgotten when another account signs in. Only what [WalletAddresses] accepts as a public address is ever
 * kept: recovery words or a private key typed by mistake are refused before anything is written.
 *
 * What the addresses held over time is kept beside, in [histories], as long as each is followed.
 */
class WalletBook(private val store: Store, val histories: WalletHistories? = null) {
    /** Where the book's text is kept. */
    interface Store {
        fun read(): String?

        fun write(text: String)
    }

    /** What came of asking to follow an address. */
    sealed interface Follow {
        /** Followed, as [address]. */
        data class Followed(val address: FollowedAddress) : Follow

        /** Not followed: the text is not a public address the app follows, for [refusal]. */
        data class NotAnAddress(val refusal: Refusal) : Follow

        /** Not followed: it is followed already, as [address] or as one of the account whose key that is. */
        data class AlreadyFollowed(val address: FollowedAddress) : Follow

        /** Not followed: the name is longer than [MAX_NAME] characters. */
        data object NameTooLong : Follow

        /** Not followed: [MAX_ADDRESSES] addresses are followed already. */
        data object TooMany : Follow
    }

    private var loaded: WalletBookText.Book? = null

    private val book: WalletBookText.Book
        get() = loaded ?: WalletBookText.decode(store.read()).also { loaded = it }

    /** The connected wallets, in the order they were connected. */
    val wallets: List<ConnectedWallet> @Synchronized get() = book.wallets

    /** The followed addresses, in the order they were added. */
    val addresses: List<FollowedAddress> @Synchronized get() = book.addresses

    /**
     * Follows the address [typed] under [name] as one of the wallet [choice], if it is a public address and is not
     * followed yet; [told] is the network its owner said it is of, as [WalletAddresses.check] takes it. A connected
     * wallet that is none any more is taken as a new one of no kind.
     */
    @Synchronized
    fun follow(typed: String, name: String, choice: WalletChoice, told: AddressKind? = null): Follow {
        val check = WalletAddresses.check(typed, told)
        if (check is AddressCheck.Refused) return Follow.NotAnAddress(check.refusal)
        val valid = check as AddressCheck.Valid
        val title = name.trim()
        val same = book.covering(valid)
        return when {
            same != null -> Follow.AlreadyFollowed(same)
            title.length > MAX_NAME -> Follow.NameTooLong
            book.addresses.size >= MAX_ADDRESSES -> Follow.TooMany
            else -> {
                val (wallets, owner) = book.chosen(choice)
                val followed = FollowedAddress(book.nextAddress(), title, valid.text, valid.kind, owner)
                save(book.copy(wallets = wallets, addresses = book.addresses + followed))
                Follow.Followed(followed)
            }
        }
    }

    /** Gives the followed address [id] the name [name]; false if it is not followed or the name is too long. */
    @Synchronized fun rename(id: String, name: String): Boolean {
        val title = name.trim()
        if (title.length > MAX_NAME || book.addresses.none { it.id == id }) return false
        save(book.copy(addresses = book.addresses.map { if (it.id == id) it.copy(name = title) else it }))
        return true
    }

    /** Keeps the connected wallet [id] as [change] makes it of what it was; false if it is not connected. */
    @Synchronized fun edit(id: String, change: (ConnectedWallet) -> ConnectedWallet): Boolean {
        if (book.wallets.none { it.id == id }) return false
        save(book.copy(wallets = book.wallets.map { if (it.id == id) change(it) else it }))
        return true
    }

    /**
     * Makes the followed address [id] one of the wallet [choice]; the id of that wallet, or null if the address is not
     * followed. The wallet it leaves without an address is connected no more.
     */
    @Synchronized fun move(id: String, choice: WalletChoice): String? {
        if (book.addresses.none { it.id == id }) return null
        val (wallets, owner) = book.chosen(choice)
        save(book.keeping(wallets, book.addresses.map { if (it.id == id) it.copy(owner = owner) else it }))
        return owner
    }

    /** Stops following the address [id] and forgets what it showed; its wallet's last one takes the wallet with it. */
    @Synchronized fun forget(id: String) =
        save(book.keeping(book.wallets, book.addresses.filterNot { it.id == id }))

    /** Disconnects the wallet [id]: its addresses and what they showed are forgotten. */
    @Synchronized fun disconnect(id: String) =
        save(book.keeping(book.wallets, book.addresses.filterNot { it.owner == id }))

    /** What the address [id] showed when last read, if it was. */
    @Synchronized fun reading(id: String): AddressReading? = book.readings[id]

    /**
     * Keeps [reading] as what [address] showed last, with what was known before of each network that failed
     * ([AddressReading.after]). Nothing is kept once the address is no longer followed, even if another address was
     * followed since under the same id.
     */
    @Synchronized fun keep(address: FollowedAddress, reading: AddressReading) {
        val followed = book.addresses.any { it.id == address.id && it.address == address.address }
        if (!followed) return
        val now = reading.after(book.readings[address.id])
        save(book.copy(readings = book.readings + (address.id to now)))
        if (histories?.saw(address.id, now) == true) ExchangeChanges.changed()
    }

    /** Forgets every followed address and what it showed: another account signs in on this phone. */
    @Synchronized fun forgetAll() {
        save(WalletBookText.Book())
        histories?.forgetAll()
    }

    private fun save(changed: WalletBookText.Book) {
        val same = changed.wallets == book.wallets && changed.addresses == book.addresses
        val before = book.addresses.mapTo(HashSet()) { it.id }
        val now = changed.addresses.mapTo(HashSet()) { it.id }
        store.write(WalletBookText.encode(changed))
        loaded = changed
        // An address followed from now on may get the id of one that is gone: nothing of that one may be left to it.
        for (id in (before - now) + (now - before)) histories?.forget(id)
        if (!same) ExchangeChanges.changed()
    }

    companion object {
        /** The most addresses followed at once: each is read from up to nine networks' nodes. */
        const val MAX_ADDRESSES = 50

        /** The longest name of a wallet or an address, in characters. */
        const val MAX_NAME = 40
    }
}
