package com.coinfolio.portfolio.data.wallets

/** How a wallet keeps its keys: on a device of its own, or in an app on a phone or a computer. */
enum class WalletGroup { HARDWARE, APP }

/**
 * The wallet an address is marked as coming from, so that the addresses are sorted as their owner thinks of them: the
 * hardware wallets apart from the wallet apps. It is only a mark: an address is read the same way whatever its wallet,
 * from the nodes of its networks. [id] is what the book's text keeps; [title] is the wallet's own name, none for
 * «another one» of its [group].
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
    OKX("okx", "OKX Wallet", WalletGroup.APP),
    OTHER("other", null, WalletGroup.APP),
    ;

    companion object {
        /**
         * The wallet kept as [id]. An address without one (followed before addresses had wallets) or with one this
         * version does not know is [OTHER]'s: it stays followed, and its owner can mark it anew.
         */
        fun of(id: String?): Wallet = entries.firstOrNull { it.id == id } ?: OTHER

        /** The wallets of [group], in the order they are offered. */
        fun of(group: WalletGroup): List<Wallet> = entries.filter { it.group == group }
    }
}
