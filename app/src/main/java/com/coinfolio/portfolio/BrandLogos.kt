package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.ui.kit.KitBrand

/**
 * The logos of the exchanges and of the wallets the app names, carried in the app (drawable-nodpi/brand_*.png, drawn
 * from the MIT-licensed set @web3icons/core; docs/third-party.md), so that they are there offline and at once. A logo
 * is its owner's trademark: it only shows which exchange or wallet a row is about. A wallet the set has no logo of
 * (Tangem, SafePal, Keystone) and «another one» get the first letter of their name instead.
 */
object BrandLogos {
    private val EXCHANGES = mapOf(
        Exchanges.BINANCE to R.drawable.brand_exchange_binance,
        Exchanges.OKX to R.drawable.brand_exchange_okx,
        Exchanges.BYBIT to R.drawable.brand_exchange_bybit,
        Exchanges.COINBASE to R.drawable.brand_exchange_coinbase,
        Exchanges.KRAKEN to R.drawable.brand_exchange_kraken,
    )

    private val WALLETS = mapOf(
        Wallet.LEDGER to R.drawable.brand_wallet_ledger,
        Wallet.TREZOR to R.drawable.brand_wallet_trezor,
        Wallet.BITBOX to R.drawable.brand_wallet_bitbox,
        Wallet.METAMASK to R.drawable.brand_wallet_metamask,
        Wallet.TRUST to R.drawable.brand_wallet_trust,
        Wallet.PHANTOM to R.drawable.brand_wallet_phantom,
        Wallet.EXODUS to R.drawable.brand_wallet_exodus,
        Wallet.RABBY to R.drawable.brand_wallet_rabby,
        Wallet.OKX to R.drawable.brand_wallet_okx,
    )

    /** The sign of the exchange [id]: its logo beside its name. */
    @JvmStatic fun exchange(id: String): KitBrand = KitBrand(Exchanges.title(id), EXCHANGES[id])

    /** The sign of [wallet], shown under [title] (its own name, or «another one» in the app's language). */
    @JvmStatic fun wallet(wallet: Wallet, title: String): KitBrand = KitBrand(title, WALLETS[wallet])
}
