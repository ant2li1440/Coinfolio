package com.coinfolio.portfolio.data.wallets.connect

import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.Wallet

/** How a wallet's app is asked for its owner's public addresses. */
sealed interface Protocol {
    /** The network whose address it tells, however many the wallet has; null when it tells of several. */
    val tells: AddressKind?

    /** Phantom's own links ([PhantomLink]). */
    data object Phantom : Protocol {
        override val tells = AddressKind.SOLANA
    }

    /** Trezor's links ([TrezorLink]), for the device that Trezor Suite works with. */
    data object Trezor : Protocol {
        override val tells = null
    }

    /** TON Connect ([TonConnect]): the wallet's links begin with [link], and it answers at [bridge] ([TonBridge]). */
    data class Ton(val link: String, val bridge: String) : Protocol {
        override val tells = AddressKind.TON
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
    TREZOR(Wallet.TREZOR, "io.trezor.suite", Protocol.Trezor),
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

    companion object {
        /** The app of [wallet] that can be asked; null when there is none. */
        fun of(wallet: Wallet): WalletApp? = entries.firstOrNull { it.wallet == wallet }
    }
}
