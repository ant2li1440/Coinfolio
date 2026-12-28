package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import org.json.JSONException
import org.json.JSONObject

/**
 * An exact amount of [coin] at an address, in whole coins (8 decimal places for bitcoin, and so on). [contract] is the
 * contract or mint of a token on the holding's network, as [Token] has it, and null for the network's own coin: two
 * tokens of one ticker are told apart by it.
 */
data class Holding(val coin: Coin, val amount: BigDecimal, val contract: String? = null)

/**
 * Reads what a Bitcoin address holds from mempool.space's public API: every coin the address received minus every
 * coin it spent, counting payments still waiting for a block (as wallets show them). Any answer that does not make
 * sense — about another address, with a missing or non-whole sum, with more spent than received — is an
 * [IOException], never a made-up amount.
 */
class BitcoinReader(private val transport: WalletTransport) {
    /** What [address] (an address [WalletAddresses] accepted as Bitcoin's) holds. */
    fun read(address: String): Holding {
        val satoshis = try {
            satoshis(JSONObject(transport.get(ENDPOINT + address)), address)
        } catch (e: JSONException) {
            throw IOException("mempool.space answered without the address's sums", e)
        }
        if (satoshis.signum() < 0) throw IOException("mempool.space counted more spent than received")
        val coin = Network.BITCOIN.coin
        return Holding(coin, BigDecimal(satoshis, coin.decimals))
    }

    /** What [answer] says [address] holds, in satoshis. */
    private fun satoshis(answer: JSONObject, address: String): BigInteger {
        if (answer.getString("address") != address) throw IOException("mempool.space answered about another address")
        return STATS.map { received(answer.getJSONObject(it)) }.fold(BigInteger.ZERO, BigInteger::add)
    }

    /** Coins received minus coins spent in [stats], in satoshis. */
    private fun received(stats: JSONObject): BigInteger = whole(stats, "funded_txo_sum") - whole(stats, "spent_txo_sum")

    private fun whole(stats: JSONObject, key: String): BigInteger {
        val value = stats.get(key)
        val text = value.toString()
        if (value !is Number || !DIGITS.matches(text)) throw IOException("mempool.space wrote $key as $text")
        return BigInteger(text)
    }

    private companion object {
        const val ENDPOINT = "https://mempool.space/api/address/"
        val STATS = listOf("chain_stats", "mempool_stats")
        val DIGITS = Regex("\\d{1,30}")
    }
}
