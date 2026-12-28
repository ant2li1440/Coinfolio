package com.coinfolio.portfolio.data.wallets

/** How a wallet keeps its keys: on a device of its own, or in an app on a phone or a computer. */
enum class WalletGroup { HARDWARE, APP }

/**
 * A kind of wallet, so that the connected ones are sorted as their owner thinks of them: the hardware wallets apart
 * from the wallet apps. The kind tells how a wallet is connected, never how its addresses are read: that is the same
 * for all, from the nodes of their networks. [id] is what the book's text keeps; [title] is the wallet's own name, none
 * for «another one» of its [group].
 */
enum class Wallet(val id: String, val title: String?, val group: WalletGroup) {
    LEDGER("ledger", "Ledger", WalletGroup.HARDWARE),
    TREZOR("trezor", "Trezor", WalletGroup.HARDWARE),
    TANGEM("tangem", "Tangem", WalletGroup.HARDWARE),
    SAFEPAL("safepal", "SafePal", WalletGroup.HARDWARE),
    KEYSTONE("keystone", "Keystone", WalletGroup.HARDWARE),
    BITBOX("bitbox", "BitBox", WalletGroup.HARDWARE),
    OTHER_DEVICE("device", null, WalletGroup.HARDWARE),
    METAMASK("metamask", "MetaMask", WalletGroup.APP),
    TRUST("trust", "Trust Wallet", WalletGroup.APP),
    PHANTOM("phantom", "Phantom", WalletGroup.APP),
    EXODUS("exodus", "Exodus", WalletGroup.APP),
    RABBY("rabby", "Rabby", WalletGroup.APP),
    COINBASE("coinbase", "Coinbase Wallet", WalletGroup.APP),
    OKX("okx", "OKX Wallet", WalletGroup.APP),
    TONKEEPER("tonkeeper", "Tonkeeper", WalletGroup.APP),
    OTHER("other", null, WalletGroup.APP),
    ;

    companion object {
        /**
         * The kind kept as [id]. One this version does not know, or none (kept before addresses had wallets), is
         * [OTHER]: the wallet stays connected.
         */
        fun of(id: String?): Wallet = entries.firstOrNull { it.id == id } ?: OTHER

        /** The wallets of [group], in the order they are offered. */
        fun of(group: WalletGroup): List<Wallet> = entries.filter { it.group == group }
    }
}

/**
 * A wallet connected to the app: the Ledger, the MetaMask… whose addresses are followed ([FollowedAddress.owner]).
 * [name] is what its owner calls it, possibly nothing. Several of one kind may be connected. It is counted in the
 * portfolio [place], in none until its owner adds it to one, and without the coins [left] out of it, each told by its
 * network and contract ([WalletCoin.key]).
 */
data class ConnectedWallet(
    val id: String,
    val wallet: Wallet,
    val name: String = "",
    val place: WalletPlace? = null,
    val left: Set<String> = emptySet(),
) {
    /** What tells the wallet among all that hold balances: the exchanges, each by its id, and the other wallets. */
    val holder: String get() = HOLDER + id

    companion object {
        /** Before the id of a wallet in its [holder]; no exchange's id has a slash. */
        const val HOLDER = "wallet/"
    }
}

/** The portfolio a wallet is counted in: its id, or null for the main one. */
data class WalletPlace(val book: String?)

/** The wallet an address is followed as one of. */
sealed interface WalletChoice {
    /** The connected wallet [id]. */
    data class Connected(val id: String) : WalletChoice

    /** One more wallet of the kind [wallet], connected with this address. */
    data class New(val wallet: Wallet) : WalletChoice
}
