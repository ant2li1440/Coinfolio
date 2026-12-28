package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import org.json.JSONObject

/**
 * An exact amount of [coin] at an address, in whole coins (8 decimal places for bitcoin, and so on). [contract] is the
 * contract or mint of a token on the holding's network, as [Token] has it, and null for the network's own coin: two
 * tokens of one ticker are told apart by it.
 */
data class Holding(val coin: Coin, val amount: BigDecimal, val contract: String? = null)

/**
 * Reads what a Bitcoin or Litecoin address holds from the public API of the network's explorer (mempool.space or, when
 * it does not answer, blockstream.info; and litecoinspace.org: they run the same software): every coin the address
 * received minus every coin it spent, counting payments still waiting for a block (as wallets show them). Any answer
 * that does not make sense — about another address, with a missing or non-whole sum, with more spent than received —
 * is an [IOException], never a made-up amount.
 */
class BitcoinReader(private val transport: WalletTransport) {
    /** What an address holds, in the coin's smallest units, and whether anything ever was paid to it. */
    data class Sums(val units: BigInteger, val used: Boolean)

    /** What [address] (an address [WalletAddresses] accepted as [network]'s) holds. */
    fun read(network: Network, address: String): Holding =
        Holding(network.coin, BigDecimal(sums(network, address).units, network.coin.decimals))

    /** The sums of [address], from the first of [network]'s explorers that answers; the first's failure when none. */
    fun sums(network: Network, address: String): Sums = asking(network) { host -> ask(host, address) }

    private fun ask(host: String, address: String): Sums = NodeAnswer(host).read("the address's sums") {
        val answer = JSONObject(transport.get("https://$host/api/address/$address"))
        check(answer.getString("address") == address) { "another address" }
        val stats = STATS.map { answer.getJSONObject(it) }
        val received = stats.map { it.whole("funded_txo_sum") }.fold(BigInteger.ZERO, BigInteger::add)
        val spent = stats.map { it.whole("spent_txo_sum") }.fold(BigInteger.ZERO, BigInteger::add)
        check(received >= spent) { "more spent than received" }
        Sums(received - spent, received.signum() > 0)
    }

    companion object {
        private val HOSTS = mapOf(
            Network.BITCOIN to listOf("mempool.space", "blockstream.info"),
            Network.LITECOIN to listOf("litecoinspace.org"),
        )
        private val STATS = listOf("chain_stats", "mempool_stats")

        /** What [question] gets from the first of [network]'s explorers that answers; the first's failure when none. */
        internal fun <T> asking(network: Network, question: (host: String) -> T): T {
            val hosts = requireNotNull(HOSTS[network]) { "$network is not read from an explorer" }
            var failure: IOException? = null
            for (host in hosts) {
                try {
                    return question(host)
                } catch (e: IOException) {
                    failure = failure ?: e
                }
            }
            throw checkNotNull(failure)
        }
    }
}
