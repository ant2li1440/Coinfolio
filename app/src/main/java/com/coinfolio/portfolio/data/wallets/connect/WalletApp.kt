package com.coinfolio.portfolio.data.wallets.connect

import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.Wallet

/** How a wallet's app is asked for its owner's public addresses. */
sealed interface Protocol {
    /** The network whose address it tells, however many the wallet has; null when it tells of several. */
    val tells: AddressKind?

    /** Whether the answer waits at a server: a wallet on another phone can be asked too, by a QR code. */
    val remote: Boolean

    /** Phantom's own links ([PhantomLink]). */
    data object Phantom : Protocol {
        override val tells = AddressKind.SOLANA
        override val remote = false
    }

    /** Trezor's links ([TrezorLink]), for the device that Trezor Suite works with. */
    data object Trezor : Protocol {
        override val tells = null
        override val remote = false
    }

    /** TON Connect ([TonConnect]): the wallet's links begin with [link], and it answers at [bridge] ([TonBridge]). */
    data class Ton(val link: String, val bridge: String) : Protocol {
        override val tells = AddressKind.TON
        override val remote = true
    }

    /**
     * WalletConnect ([WalletConnect], [WalletRelay]): [link] opens the wallet with the question, null for a wallet that
     * has no such link and takes the question from a QR code or pasted.
     */
    data class WalletConnect(val link: String?) : Protocol {
        override val tells = null
        override val remote = true
    }
}

/**
 * The wallets whose apps tell this one the owner's public addresses, once the owner agrees there: the [wallet], its
 * app's [id] in the app stores and the [protocol] it is asked by. [whole] says that the address it tells is of the
 * network the wallet is mostly for; the others keep most of what they hold on networks they do not tell of this way. A
 * wallet that is none of these is connected by its addresses alone. Nothing but addresses is asked for: no signature,
 * no permission.
 */
enum class WalletApp(val wallet: Wallet, val id: String, val protocol: Protocol, val whole: Boolean = true) {
    LEDGER(Wallet.LEDGER, "com.ledger.live", Protocol.WalletConnect("ledgerlive://wc?uri=")),
    TREZOR(Wallet.TREZOR, "io.trezor.suite", Protocol.Trezor),
    TANGEM(Wallet.TANGEM, "com.tangem.wallet", Protocol.WalletConnect("tangem://wc?uri=")),
    BITBOX(Wallet.BITBOX, "ch.shiftcrypto.bitboxapp", Protocol.WalletConnect(null), whole = false),
    METAMASK(Wallet.METAMASK, "io.metamask", Protocol.WalletConnect("metamask://wc?uri=")),
    TRUST(Wallet.TRUST, "com.wallet.crypto.trustapp", Protocol.WalletConnect("https://link.trustwallet.com/wc?uri=")),
    RABBY(Wallet.RABBY, "com.debank.rabbymobile", Protocol.WalletConnect(null)),
    PHANTOM(Wallet.PHANTOM, "app.phantom", Protocol.Phantom),
    TONKEEPER(
        Wallet.TONKEEPER,
        "com.ton_keeper",
        Protocol.Ton("https://app.tonkeeper.com/ton-connect", "https://bridge.tonapi.io/bridge"),
    ),
    SAFEPAL(
        Wallet.SAFEPAL,
        "io.safepal.wallet",
        Protocol.Ton("https://link.safepal.io/ton-connect", "https://ton-bridge.safepal.com/tonbridge/v1/bridge"),
        whole = false,
    ),
    OKX(
        Wallet.OKX,
        "com.okx.wallet",
        Protocol.Ton(
            "https://web3.okx.com/download?appendQuery=true&deeplink=okxwallet://web3/wallet/tonconnect",
            "https://web3.okx.com/tonbridge/discover/rpc/bridge",
        ),
        whole = false,
    ),
    ;

    /** Whether a link opens the app with the question. */
    val opens: Boolean get() = protocol !is Protocol.WalletConnect || protocol.link != null

    companion object {
        /** The app of [wallet] that can be asked; null when there is none. */
        fun of(wallet: Wallet): WalletApp? = entries.firstOrNull { it.wallet == wallet }
    }
}
