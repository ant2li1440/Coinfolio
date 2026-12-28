package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.EarnPosition
import com.coinfolio.portfolio.data.EarnReading
import com.coinfolio.portfolio.data.EarnReward
import com.coinfolio.portfolio.data.EarnTerms
import com.coinfolio.portfolio.data.StakePlace

/*
 * What the connected wallets have staked on their networks, told as an exchange's earn products are: each wallet a
 * place, each network a source of it. All these coins are among what the wallet holds.
 */

/** Of the wallets counted in the portfolio [book] (null is the main one): each that staked anything. */
fun WalletsState.stakesIn(book: String?): List<StakePlace> = walletsIn(book).mapNotNull(::stakes)

/** How many positions are in wallets counted in other portfolios than [book]. */
fun WalletsState.stakesBeside(book: String?): Int =
    wallets.filter { it.place != null && it.place != WalletPlace(book) }.sumOf { stakes(it)?.stakes?.size ?: 0 }

/** How many positions are in wallets counted in no portfolio. */
fun WalletsState.stakesUncounted(): Int = wallets.filter { it.place == null }.sumOf { stakes(it)?.stakes?.size ?: 0 }

/** What of the coins counted with [wallet] is staked; null when nothing is, as far as its networks told. */
private fun WalletsState.stakes(wallet: ConnectedWallet): StakePlace? {
    val staked = counted(wallet).stakes.ifEmpty { return null }
    val coins = staked.map { it.network.coin }.distinct()
    val usd = prices?.usd.orEmpty()
    return StakePlace(
        wallet.holder,
        staked.map { it.told() },
        coins.mapNotNull { coin -> usd[coin.priceId]?.let { coin.ticker to it } }.toMap(),
        coins.associate { it.ticker to it.priceId },
    )
}

private fun NetworkStakes.told(): EarnReading {
    val ticker = network.coin.ticker
    val positions = reading.parts.map { part ->
        val rewards = listOfNotNull(part.reward?.let { EarnReward(ticker, it.toDouble()) })
        val terms = EarnTerms(part.place, until = part.until)
        EarnPosition(ticker, part.amount.toDouble(), part.kind, terms, rewards, inBalance = true)
    }
    return EarnReading(network.title, at, positions, reading.failure, reading.over)
}
