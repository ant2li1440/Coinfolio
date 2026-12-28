@file:JvmName("WalletPlaces")

package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.domain.ExchangeBalance

/*
 * The connected wallets in the portfolios. A wallet is counted in one portfolio at most, from the moment its owner adds
 * it there, as an exchange is: what it holds adds to the portfolio's value alone, since what was paid for it is not
 * known. Its owner may leave some of its coins out.
 */

/** Names the connected wallet [id] [name]; false if it is not connected or the name is too long. */
fun WalletBook.renameWallet(id: String, name: String): Boolean {
    val title = name.trim()
    return title.length <= WalletBook.MAX_NAME && edit(id) { it.copy(name = title) }
}

/** Counts the wallet [id] in [place], or in no portfolio for null, from now on; [without] more coins left out. */
fun WalletBook.count(id: String, place: WalletPlace?, without: Collection<String> = emptyList()): Boolean =
    edit(id) { it.copy(place = place, left = it.left + without) }

/** Leaves the coin [key] ([WalletCoin.key]) of the wallet [id] [out] of the portfolio, or counts it again. */
fun WalletBook.leave(id: String, key: String, out: Boolean): Boolean =
    edit(id) { it.copy(left = if (out) it.left + key else it.left - key) }

/**
 * The account's portfolios besides the main one are [books], and no other: a wallet counted in one that is none of
 * them (it was deleted) is counted in none from now on, until its owner adds it to another.
 */
fun WalletBook.keepBooks(books: Collection<String>) = wallets
    .filter { wallet -> wallet.place?.book?.let { it !in books } == true }
    .forEach { wallet -> count(wallet.id, null) }

/** What the wallet holds that is counted with it: all but the coins left out of it. */
fun WalletsState.counted(wallet: ConnectedWallet): WalletHoldings {
    val holdings = holdings(wallet.id)
    return holdings.copy(coins = holdings.coins.filter { it.key !in wallet.left })
}

/** The wallets counted in the portfolio [book] (null is the main one). */
fun WalletsState.walletsIn(book: String?): List<ConnectedWallet> = wallets.filter { it.place == WalletPlace(book) }

/** What the wallets counted in the portfolio [book] (null is the main one) hold, at the prices fetched last. */
fun WalletsState.heldIn(book: String?): List<ExchangeBalance> = walletsIn(book).flatMap { wallet ->
    counted(wallet).coins.map { held ->
        val coin = held.coin
        val price = prices?.usd?.get(coin.priceId)
        ExchangeBalance(wallet.holder, coin.ticker, held.amount.toDouble(), price, coin = coin.priceId)
    }
}

/** What the wallets are worth, in USD, by the portfolio each is counted in (its id; null for the main one). */
fun WalletsState.worthByBook(): Map<String?, Double> = wallets.filter { it.place != null }
    .groupBy({ it.place?.book }, { counted(it).worth(prices) ?: 0.0 })
    .mapValues { it.value.sum() }

/** The ticker the wallets show the coin [id] (CoinGecko's) by; null when none holds it. */
fun WalletsState.ticker(id: String): String? = readings.values.asSequence()
    .flatMap { it.networks }.flatMap { it.held }.firstOrNull { it.coin.priceId == id }?.coin?.ticker
