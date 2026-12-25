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
)

/** What one network showed for an address. */
sealed interface NetworkReading {
    val network: Network

    /** The [holdings] the network's node gave. */
    data class Read(override val network: Network, val holdings: List<Holding>) : NetworkReading

    /** The node could not be read, for the reason in [message]. */
    data class Failed(override val network: Network, val message: String) : NetworkReading
}

/** What the networks of an address showed when it was last read, at [at] (milliseconds since 1970). */
data class AddressReading(val at: Long, val networks: List<NetworkReading>)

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

        /** Not followed: the address is followed already, as [address]. */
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
     * followed yet.
     */
    @Synchronized fun follow(typed: String, name: String, wallet: Wallet = Wallet.OTHER): Follow {
        val check = WalletAddresses.check(typed)
        if (check is AddressCheck.Refused) return Follow.NotAnAddress(check.refusal)
        val valid = check as AddressCheck.Valid
        val title = name.trim()
        val same = book.addresses.firstOrNull { it.kind == valid.kind && it.address == valid.text }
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
     * Keeps [reading] as what [address] showed last. Nothing is kept once the address is no longer followed, even if
     * another address was followed since under the same id.
     */
    @Synchronized fun keep(address: FollowedAddress, reading: AddressReading) {
        val followed = book.addresses.any { it.id == address.id && it.address == address.address }
        if (followed) save(book.copy(readings = book.readings + (address.id to reading)))
    }

    /** Forgets every followed address and what it showed: another account signs in on this phone. */
    @Synchronized fun forgetAll() {
        save(WalletBookText.Book(emptyList(), emptyMap()))
    }

    private fun save(changed: WalletBookText.Book) {
        store.write(WalletBookText.encode(changed))
        loaded = changed
    }

    companion object {
        /** The most addresses followed at once: each is read from up to five networks' nodes. */
        const val MAX_ADDRESSES = 20

        /** The longest name of an address, in characters. */
        const val MAX_NAME = 40
    }
}
