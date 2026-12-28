package com.coinfolio.portfolio.data.wallets

/**
 * A public address the user follows, under the [name] they gave it (possibly empty), marked as an address of [wallet]
 * ([Wallet.OTHER] until its owner says which).
 */
data class FollowedAddress(
    val id: String,
    val name: String,
    val address: String,
    val kind: AddressKind,
    val wallet: Wallet = Wallet.OTHER,
) {
    /** Whether [address] is the public key of a whole account and not a single address. */
    val isAccount: Boolean get() = AccountKey.looks(address)
}

/** What one network showed for an address. */
sealed interface NetworkReading {
    val network: Network

    /** What the address holds on the network as last known: read now, or before the node failed. */
    val held: List<Holding>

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
    ) : NetworkReading {
        override val held: List<Holding> get() = holdings
    }

    /**
     * The node could not be read, for the reason in [message]; [last] is what it gave the last time it could, null if
     * it never did. A node that fails says nothing of the coins, so what was known of them stays.
     */
    data class Failed(override val network: Network, val message: String, val last: LastRead? = null) :
        NetworkReading {
        override val held: List<Holding> get() = last?.holdings.orEmpty()
        override val used: List<String> get() = last?.used.orEmpty()
    }
}

/** The [holdings] a network's node gave at [at] (milliseconds since 1970), before it failed, and what was [used]. */
data class LastRead(val at: Long, val holdings: List<Holding>, val used: List<String> = emptyList())

/** What the networks of an address showed when it was last read, at [at] (milliseconds since 1970). */
data class AddressReading(val at: Long, val networks: List<NetworkReading>) {
    /**
     * This reading with what [before], the reading before it, knew of each network that failed now: its node's last
     * answer, read by [before] or kept by it already.
     */
    fun after(before: AddressReading?): AddressReading {
        if (before == null) return this
        return copy(
            networks = networks.map { now ->
                if (now is NetworkReading.Failed && now.last == null) now.copy(last = before.last(now.network)) else now
            },
        )
    }

    /** What [network]'s node gave when it last answered, up to this reading; null if it never did. */
    private fun last(network: Network): LastRead? = when (val then = networks.firstOrNull { it.network == network }) {
        null -> null
        is NetworkReading.Read -> LastRead(at, then.holdings, then.used)
        is NetworkReading.Failed -> then.last
    }
}

/**
 * The addresses the user follows on this phone and what each showed when last read. Kept only on this phone, as one
 * text in [store] (never in the cloud), and forgotten when another account signs in. Only what [WalletAddresses]
 * accepts as a public address is ever kept: recovery words or a private key typed by mistake are refused before
 * anything is written.
 */
class WalletBook(private val store: Store) {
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

    /** The followed addresses, in the order they were added. */
    @Synchronized fun addresses(): List<FollowedAddress> = book.addresses

    /**
     * Follows the address [typed] under [name] as an address of [wallet], if it is a public address and is not
     * followed yet; [told] is the network its owner said it is of, as [WalletAddresses.check] takes it.
     */
    @Synchronized
    fun follow(typed: String, name: String, wallet: Wallet = Wallet.OTHER, told: AddressKind? = null): Follow {
        val check = WalletAddresses.check(typed, told)
        if (check is AddressCheck.Refused) return Follow.NotAnAddress(check.refusal)
        val valid = check as AddressCheck.Valid
        val title = name.trim()
        val same = book.addresses.firstOrNull { it.covers(valid) }
        return when {
            same != null -> Follow.AlreadyFollowed(same)
            title.length > MAX_NAME -> Follow.NameTooLong
            book.addresses.size >= MAX_ADDRESSES -> Follow.TooMany
            else -> {
                val id = ((book.addresses.maxOfOrNull { it.id.toLongOrNull() ?: 0L } ?: 0L) + 1).toString()
                val followed = FollowedAddress(id, title, valid.text, valid.kind, wallet)
                save(book.copy(addresses = book.addresses + followed))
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

    /** Marks the followed address [id] as an address of [wallet]; false if it is not followed. */
    @Synchronized fun mark(id: String, wallet: Wallet): Boolean {
        if (book.addresses.none { it.id == id }) return false
        save(book.copy(addresses = book.addresses.map { if (it.id == id) it.copy(wallet = wallet) else it }))
        return true
    }

    /** Stops following the address [id] and forgets what it showed. */
    @Synchronized fun forget(id: String) {
        save(book.copy(addresses = book.addresses.filterNot { it.id == id }, readings = book.readings - id))
    }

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
        save(book.copy(readings = book.readings + (address.id to reading.after(book.readings[address.id]))))
    }

    /** Forgets every followed address and what it showed: another account signs in on this phone. */
    @Synchronized fun forgetAll() {
        save(WalletBookText.Book(emptyList(), emptyMap()))
    }

    /** Whether [other] is this address, its account's key written otherwise, or one of that account's addresses. */
    private fun FollowedAddress.covers(other: AddressCheck.Valid): Boolean = kind == other.kind && (
        address == other.text || AccountKey.same(address, other.text) ||
            book.readings[id]?.networks.orEmpty().any { other.text in it.used }
        )

    private fun save(changed: WalletBookText.Book) {
        store.write(WalletBookText.encode(changed))
        loaded = changed
    }

    companion object {
        /** The most addresses followed at once: each is read from up to nine networks' nodes. */
        const val MAX_ADDRESSES = 20

        /** The longest name of an address, in characters. */
        const val MAX_NAME = 40
    }
}
