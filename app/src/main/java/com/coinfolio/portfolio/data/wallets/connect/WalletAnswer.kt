package com.coinfolio.portfolio.data.wallets.connect

/** What a wallet's app answered when it was asked which addresses its owner shows. */
sealed interface WalletAnswer {
    /**
     * Its owner agreed: the public [addresses], or public keys of accounts, as the wallet writes them; [names] are what
     * some of them are followed under, when there are several.
     */
    data class Shown(val addresses: List<String>, val names: Map<String, String> = emptyMap()) : WalletAnswer

    /** Its owner said no. */
    data object Refused : WalletAnswer

    /** The wallet could not: [why], in its own words or the app's, for the log and not for the screen. */
    data class Failed(val why: String) : WalletAnswer
}
