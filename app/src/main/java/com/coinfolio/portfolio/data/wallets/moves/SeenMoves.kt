package com.coinfolio.portfolio.data.wallets.moves

import com.coinfolio.portfolio.data.ExchangeHistory
import com.coinfolio.portfolio.data.wallets.Coin
import com.coinfolio.portfolio.data.wallets.Network
import java.math.BigDecimal

/**
 * What changed at an address as far as the app saw it: the differences between one reading of its balances ([seen]) and
 * the next, the newest first, each at the time of the reading that showed it. What the address held when it was first
 * read is no change. [network] is the address's, null when it is on several; [coin] tells a coin by its price id, and
 * one it does not know is left out.
 */
internal fun seenMoves(seen: ExchangeHistory, network: Network?, coin: (String) -> Coin?): List<WalletMove> {
    val held = HashMap<String, BigDecimal>()
    val moves = ArrayList<WalletMove>()
    seen.sightings.forEachIndexed { index, sighting ->
        for ((id, balance) in sighting.changed) {
            val now = BigDecimal.valueOf(balance.quantity)
            val change = now - (held.put(id, now) ?: BigDecimal.ZERO)
            val known = if (index == 0) null else coin(id)
            known?.let { moves += WalletMove(network, null, sighting.at, it, change) }
        }
    }
    return moves.reversed()
}
