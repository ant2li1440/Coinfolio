package com.coinfolio.portfolio.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Says when what the exchanges add to portfolios' records may have changed: something new is kept of an exchange
 * (its balances, its trades, its transfers) or of a followed address of a wallet, an exchange or a wallet is
 * connected, disconnected or counted in another portfolio, or a past day's price was found. What they add
 * ([ExchangeBooks]) is then worth working out again.
 */
object ExchangeChanges {
    private val changes = MutableStateFlow(0L)

    /** A number that grows with each change. */
    val count: StateFlow<Long> get() = changes

    internal fun changed() = changes.update { it + 1 }
}
