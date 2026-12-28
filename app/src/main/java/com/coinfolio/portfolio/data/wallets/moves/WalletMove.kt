package com.coinfolio.portfolio.data.wallets.moves

import com.coinfolio.portfolio.data.wallets.Coin
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.TokenCatalogue
import java.math.BigDecimal

/**
 * What one transaction changed at a followed address: [quantity] of [coin] came at [time] (milliseconds), or left when
 * it is below zero, on [network] (null when it is one of several and not known which). [id] is the transaction's own
 * name there; null when the app only saw that the balance had changed.
 */
data class WalletMove(
    val network: Network?,
    val id: String?,
    val time: Long,
    val coin: Coin,
    val quantity: BigDecimal,
)

/** A transaction as a network tells it: its [id], its [time] (milliseconds), and what it changed at an address. */
internal class Transaction(val id: String, val time: Long) {
    /** What came, or left (below zero), in smallest units, by the token's contract; the network's own coin by null. */
    private val units = LinkedHashMap<String?, BigDecimal>()

    /** What the network took from the address for the transaction. */
    var fee: BigDecimal = BigDecimal.ZERO

    fun add(contract: String?, amount: BigDecimal) {
        units.merge(contract, amount, BigDecimal::add)
    }

    /**
     * What it changed at the address, on [network]: of the network's own coin and of the tokens [catalogue] knows. What
     * only paid for the transaction is no move of its own: the network's fee, and the little that goes with a token.
     */
    fun moves(network: Network, catalogue: TokenCatalogue): List<WalletMove> {
        val changed = units.filterValues { it.signum() != 0 }
        val sent = changed.any { (contract, amount) -> contract != null && amount.signum() < 0 }
        val cost = if (sent) maxOf(fee, WITH_TOKEN[network] ?: BigDecimal.ZERO) else fee
        return changed.filterNot { (contract, amount) -> contract == null && amount.negate() in SOME..cost }
            .mapNotNull { (contract, amount) ->
                val coin = if (contract == null) network.coin else catalogue.find(network, contract)?.coin
                coin?.let { WalletMove(network, id, time, it, amount.movePointLeft(it.decimals)) }
            }
    }

    private companion object {
        /** The smallest unit of a coin: less than none is left out, and none is no change. */
        val SOME: BigDecimal = BigDecimal.ONE

        /**
         * How much of the network's own coin goes along with a token at most, beside the fee it tells of, in smallest
         * units: on TON to the contracts on the way, on Solana for the place the token gets at the other end.
         */
        val WITH_TOKEN = mapOf(
            Network.TON to BigDecimal("300000000"),
            Network.SOLANA to BigDecimal("5000000"),
        )
    }
}
