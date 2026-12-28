package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import java.util.Locale
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Reads what an address holds on an Ethereum-like network from that network's public node, in one JSON-RPC batch:
 * which network the node serves (`eth_chainId`, so a wrong node is never believed), the network's coin
 * (`eth_getBalance`) and every listed token (`balanceOf` of the token's contract, through `eth_call`). The node only
 * learns the public address. Amounts are exact; an answer that does not make sense — another network, a missing or
 * malformed result, an error from the node — is an [IOException], never a made-up amount.
 */
class EvmReader(private val transport: WalletTransport) {
    /** A network's public node: where it answers, and the chain id it must answer with. */
    private class Node(val url: String, val chainId: Long)

    /**
     * What [address] (an address [WalletAddresses] accepted as Ethereum-like) holds on [network]: its coin first,
     * then each token of [Tokens.of] in that order, zero amounts included.
     */
    fun read(network: Network, address: String): List<Holding> {
        val node = requireNotNull(NODES[network]) { "$network is not an Ethereum-like network" }
        require(ADDRESS.matches(address)) { "Not an Ethereum-like address" }
        val owner = address.lowercase(Locale.ROOT).removePrefix("0x")
        val tokens = Tokens.of(network)
        val calls = listOf(
            call(CHAIN, "eth_chainId", ""),
            call(BALANCE, "eth_getBalance", "\"0x$owner\",\"latest\""),
        ) + tokens.mapIndexed { index, token ->
            val contract = token.contract.lowercase(Locale.ROOT)
            call(FIRST_TOKEN + index, "eth_call", """{"to":"$contract","data":"$BALANCE_OF$PADDING$owner"},"latest"""")
        }
        val results = results(transport.post(node.url, calls.joinToString(",", "[", "]")), calls.size)
        if (number(results.getValue(CHAIN), QUANTITY) != BigInteger.valueOf(node.chainId)) {
            throw IOException("The node for $network answered for another network")
        }
        val coin = Holding(network.coin, amount(number(results.getValue(BALANCE), QUANTITY), network.coin))
        return listOf(coin) + tokens.mapIndexed { index, token ->
            val units = number(results.getValue(FIRST_TOKEN + index), WORD)
            Holding(token.coin, amount(units, token.coin), token.contract)
        }
    }

    private fun call(id: Int, method: String, params: String) =
        """{"jsonrpc":"2.0","id":$id,"method":"$method","params":[$params]}"""

    /** Each call's result by its id, 0 until [count]: the answers of a batch may come in any order. */
    private fun results(reply: String, count: Int): Map<Int, String> {
        val results = try {
            val answers = JSONArray(reply)
            (0 until answers.length()).associate { result(answers.getJSONObject(it)) }
        } catch (e: JSONException) {
            throw IOException("The node's answer is not a batch of results", e)
        }
        if ((0 until count).any { it !in results }) throw IOException("The node left calls unanswered")
        return results
    }

    /** One answer's id and result; an answer with an error is the error. */
    private fun result(answer: JSONObject): Pair<Int, String> {
        val error = answer.optJSONObject("error")
        if (error != null) throw IOException("The node refused a call: ${error.optString("message").take(MESSAGE)}")
        return answer.getInt("id") to answer.getString("result")
    }

    /** The number written as [text], which must be hex in [shape]. */
    private fun number(text: String, shape: Regex): BigInteger {
        if (!shape.matches(text)) throw IOException("The node wrote a number as ${text.take(MESSAGE)}")
        return BigInteger(text.removePrefix("0x"), HEX)
    }

    private fun amount(units: BigInteger, coin: Coin) = BigDecimal(units, coin.decimals)

    private companion object {
        const val CHAIN = 0
        const val BALANCE = 1
        const val FIRST_TOKEN = 2
        const val HEX = 16
        const val MESSAGE = 80
        const val BALANCE_OF = "0x70a08231"
        const val PADDING = "000000000000000000000000"
        val ADDRESS = Regex("0[xX]\\p{XDigit}{40}")
        val QUANTITY = Regex("0x\\p{XDigit}{1,64}")
        val WORD = Regex("0x\\p{XDigit}{64}")
        val NODES = mapOf(
            Network.ETHEREUM to Node("https://ethereum-rpc.publicnode.com", chainId = 1),
            Network.ARBITRUM to Node("https://arb1.arbitrum.io/rpc", chainId = 42_161),
            Network.BASE to Node("https://mainnet.base.org", chainId = 8_453),
            Network.BSC to Node("https://bsc-dataseed.bnbchain.org", chainId = 56),
        )
    }
}
