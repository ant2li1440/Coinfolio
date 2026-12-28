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
 * Reads what a Bitcoin or Litecoin address holds from the public API of the network's explorer (mempool.space, and
 * litecoinspace.org, which runs the same software): every coin the address received minus every coin it spent, counting
 * payments still waiting for a block (as wallets show them). Any answer that does not make sense — about another
 * address, with a missing or non-whole sum, with more spent than received — is an [IOException], never a made-up
 * amount.
 */
class BitcoinReader(private val transport: WalletTransport) {
    /** What [address] (an address [WalletAddresses] accepted as [network]'s) holds. */
    fun read(network: Network, address: String): Holding {
        val host = requireNotNull(HOSTS[network]) { "$network is not read from an explorer" }
        val satoshis = NodeAnswer(host).read("the address's sums") {
            val answer = JSONObject(transport.get("https://$host/api/address/$address"))
            check(answer.getString("address") == address) { "another address" }
            STATS.map { received(answer.getJSONObject(it)) }.fold(BigInteger.ZERO, BigInteger::add)
                .also { check(it.signum() >= 0) { "more spent than received" } }
        }
        return Holding(network.coin, BigDecimal(satoshis, network.coin.decimals))
    }

    /** Coins received minus coins spent in [stats], in satoshis. */
    private fun received(stats: JSONObject): BigInteger =
        stats.whole("funded_txo_sum") - stats.whole("spent_txo_sum")

    private companion object {
        val HOSTS = mapOf(Network.BITCOIN to "mempool.space", Network.LITECOIN to "litecoinspace.org")
        val STATS = listOf("chain_stats", "mempool_stats")
    }
}
