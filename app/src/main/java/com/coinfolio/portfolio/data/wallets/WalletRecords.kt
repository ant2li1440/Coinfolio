@file:JvmName("WalletRecords")

package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.OwnAddress
import com.coinfolio.portfolio.domain.ExchangeBalance

/*
 * The wallets counted in a portfolio beside its records. Coins that came to them from the portfolio's exchanges are
 * among the records already, bought there (PortfolioLedger); whatever else they hold is over the records.
 */

/**
 * What the wallets counted in the portfolio [book] (null is the main one) hold, at the prices fetched last. As much of
 * each coin as its records account for ([stored], by coin id: HeldRecords.stored) is told apart, as in them already
 * ([ExchangeBalance.inRecords]).
 */
@JvmOverloads
fun WalletsState.heldIn(book: String?, stored: Map<String, Double> = emptyMap()): List<ExchangeBalance> {
    val unmet = HashMap(stored)
    return walletsIn(book).flatMap { wallet ->
        counted(wallet).coins.flatMap { held ->
            val (ticker, coin) = held.coin
            val price = prices?.usd?.get(coin)
            val amount = held.amount.toDouble()
            val known = unmet[coin] ?: 0.0
            // The two are sums of the same amounts made apart: a hair's breadth between them is none.
            val recorded = if (amount - known <= amount * SAME_QUANTITY) amount else known
            unmet[coin] = known - recorded
            listOf(recorded to true, amount - recorded to false).filter { it.first > 0 }
                .map { (part, inRecords) -> ExchangeBalance(wallet.holder, ticker, part, price, inRecords, coin) }
        }
    }
}

/** Two quantities this near, as a part of the larger, are one. */
private const val SAME_QUANTITY = 1e-9

/**
 * How much of each coin that the records account for in the wallets counted in [book] ([stored]) is in none of them,
 * by coin id: it is on its way there, or is gone and too little to tell yet.
 */
fun WalletsState.away(book: String?, stored: Map<String, Double>): Map<String, Double> {
    val held = heldIn(book).groupingBy { it.coin }.fold(0.0) { sum, balance -> sum + balance.quantity }
    return stored.mapValues { (coin, quantity) -> quantity - (held[coin] ?: 0.0) }.filterValues { it > 0 }
}

/** What the wallets counted in [book] hold over the records, which account for [stored] of it, is worth in USD. */
fun WalletsState.worthOver(book: String?, stored: Map<String, Double>): Double =
    heldIn(book, stored).filter { !it.inRecords }.sumOf { it.value ?: 0.0 }

/**
 * The followed addresses of the wallets counted in the portfolio [book] (null is the main one) as the records of its
 * exchanges need them: each that was read whole once, and an account with all its addresses. An address of an account
 * that is followed too is the account's. A coin its owner left out of the wallet on one network is left out of this
 * on all. Reads files: not for the main thread.
 */
fun WalletBook.ownIn(book: String?): List<OwnAddress> {
    val state = shown()
    val counted = state.walletsIn(book).associateBy { it.id }
    return state.addresses.filter { it.owner in counted && state.account(it) == null }.mapNotNull { address ->
        val networks = state.readings[address.id]?.networks.orEmpty()
        val out = counted.getValue(address.owner).left
        val left = networks.flatMap { it.coins }.filter { it.key in out }.mapTo(HashSet()) { it.coin.priceId }
        val marks = (networks.flatMap { it.used } + address.address).mapNotNullTo(HashSet(), PublicMark::ofAddress)
        histories?.of(address.id)?.takeIf { it.sightings.isNotEmpty() }?.let { OwnAddress(marks, left, it) }
    }
}
