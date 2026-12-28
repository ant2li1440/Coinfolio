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
 * (`eth_getBalance`) and every token of [catalogue], all in one `eth_call` of a contract that asks each token for the
 * address's balance (`balances(address[],address[])`; the one MetaMask uses on that network). The node only learns
 * the public address. Amounts are exact; an answer that does not make sense — another network, a missing or malformed
 * result, an error from the node — is an [IOException], never a made-up amount.
 */
class EvmReader(private val transport: WalletTransport, private val catalogue: TokenCatalogue) {
    /**
     * A network's public node: where it answers (over HTTPS), the chain id it must answer with, and the network's
     * contract that reads many balances at once.
     */
    private class Node(place: String, val chainId: Long, val balances: String) {
        val url = "https://$place"
    }

    /**
     * What [address] (an address [WalletAddresses] accepted as Ethereum-like) holds on [network]: its coin first, even
     * when it holds none, then each token of [catalogue] that it holds, in the catalogue's order.
     */
    fun read(network: Network, address: String): List<Holding> {
        val node = requireNotNull(NODES[network]) { "$network is not an Ethereum-like network" }
        require(ADDRESS.matches(address)) { "Not an Ethereum-like address" }
        val owner = address.lowercase(Locale.ROOT).removePrefix("0x")
        val tokens = catalogue.of(network)
        val calls = listOf(
            call(CHAIN, "eth_chainId", ""),
            call(COIN, "eth_getBalance", "\"0x$owner\",\"latest\""),
            call(TOKENS, "eth_call", """{"to":"${node.balances}","data":"${question(owner, tokens)}"},"latest""""),
        )
        val results = results(transport.post(node.url, calls.joinToString(",", "[", "]")), calls.size)
        if (number(results.getValue(CHAIN), QUANTITY) != BigInteger.valueOf(node.chainId)) {
            throw IOException("The node for $network answered for another network")
        }
        val coin = Holding(network.coin, amount(number(results.getValue(COIN), QUANTITY), network.coin))
        val held = tokens.zip(units(results.getValue(TOKENS), tokens.size)).filter { (_, units) -> units.signum() > 0 }
        return listOf(coin) + held.map { (token, units) ->
            Holding(token.coin, amount(units, token.coin), token.contract)
        }
    }

    /** The call's data that asks for [owner]'s balance of each of [tokens]: two arrays, of owners and of tokens. */
    private fun question(owner: String, tokens: List<Token>): String {
        val owners = word(1) + PADDING + owner
        val contracts = tokens.joinToString("") { PADDING + it.contract.lowercase(Locale.ROOT).removePrefix("0x") }
        return BALANCES + word(2 * WORD) + word(2 * WORD + owners.length / 2) + owners + word(tokens.size) + contracts
    }

    /** The [count] balances written in [result]: an array's place, its length, and each balance, a word each. */
    private fun units(result: String, count: Int): List<BigInteger> {
        if (!WORDS.matches(result)) throw IOException("The node wrote the balances as ${result.take(MESSAGE)}")
        val words = result.removePrefix("0x").chunked(2 * WORD).map { BigInteger(it, HEX) }
        if (words.take(2) != listOf(WORD, count).map { BigInteger.valueOf(it.toLong()) } || words.size != 2 + count) {
            throw IOException("The node answered ${words.size} words for $count balances")
        }
        return words.drop(2)
    }

    /** [number] as one word of a call's data, in hex. */
    private fun word(number: Int) = number.toString(HEX).padStart(2 * WORD, '0')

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
        const val COIN = 1
        const val TOKENS = 2
        const val HEX = 16
        const val MESSAGE = 80

        /** The bytes in a word of a call's data. */
        const val WORD = 32

        /** `balances(address[],address[])` in a call's data. */
        const val BALANCES = "0xf0002ea9"
        const val PADDING = "000000000000000000000000"
        val ADDRESS = Regex("0[xX]\\p{XDigit}{40}")
        val QUANTITY = Regex("0x\\p{XDigit}{1,64}")
        val WORDS = Regex("0x(\\p{XDigit}{64})+")
        val NODES = mapOf(
            Network.ETHEREUM to
                Node("ethereum-rpc.publicnode.com", chainId = 1, "0xb1f8e55c7f64d203c1400b9d8555d050f94adf39"),
            Network.ARBITRUM to
                Node("arb1.arbitrum.io/rpc", chainId = 42_161, "0x151e24a486d7258dd7c33fb67e4bb01919b7b32c"),
            Network.BASE to
                Node("mainnet.base.org", chainId = 8_453, "0x6aa75276052d96696134252587894ef5ffa520af"),
            Network.BSC to
                Node("bsc-dataseed.bnbchain.org", chainId = 56, "0x2352c63a83f9fd126af8676146721fa00924d7e4"),
            Network.POLYGON to
                Node("polygon-bor-rpc.publicnode.com", chainId = 137, "0x2352c63a83f9fd126af8676146721fa00924d7e4"),
            Network.OPTIMISM to
                Node("mainnet.optimism.io", chainId = 10, "0xb1c568e9c3e6bdaf755a60c7418c269eb11524fc"),
            Network.AVALANCHE to
                Node("api.avax.network/ext/bc/C/rpc", chainId = 43_114, "0xd023d153a0dfa485130ecfde2faa7e612ef94818"),
            Network.LINEA to
                Node("rpc.linea.build", chainId = 59_144, "0xf62e6a41561b3650a69bb03199c735e3e3328c0d"),
            Network.ZKSYNC to
                Node("mainnet.era.zksync.io", chainId = 324, "0x458fed3144680a5b8bcfaa0f9594aa19b4ea2d34"),
        )
    }
}
