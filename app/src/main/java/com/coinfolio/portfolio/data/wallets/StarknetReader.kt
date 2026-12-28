package com.coinfolio.portfolio.data.wallets

import java.math.BigDecimal
import java.math.BigInteger
import org.json.JSONArray

/**
 * Reads what an address holds on Starknet from a public node, in one JSON-RPC batch: which network the node serves,
 * the balance of STRK, and of every token of [catalogue]. As on the Ethereum-like networks the node cannot say which
 * tokens an address holds, so only those are looked for. An answer that does not make sense is an
 * [java.io.IOException], never a made-up amount.
 */
class StarknetReader(private val transport: WalletTransport, private val catalogue: TokenCatalogue) {
    /** What [address] (an address [WalletAddresses] accepted as Starknet's) holds. */
    fun read(address: String): NetworkReading.Read {
        val owner = HexAddress.short(address)
        val contracts = listOf(STRK) + catalogue.of(Network.STARKNET).map { HexAddress.short(it.contract) }
        val balances = NodeAnswer("Starknet's node").read("the balances") {
            val calls = listOf(call(0, "starknet_chainId", "")) + contracts.mapIndexed { index, contract ->
                val selector = if (contract in SNAKE) BALANCE_OF_SNAKE else BALANCE_OF
                val asked = """"entry_point_selector":"$selector","calldata":["$owner"]"""
                call(index + 1, "starknet_call", """{"contract_address":"$contract",$asked},"latest"""")
            }
            balances(results(transport.post(ENDPOINT, calls.joinToString(",", "[", "]")), calls.size))
        }
        val held = contracts.drop(1).zip(balances.drop(1)).filter { (_, units) -> units.signum() > 0 }
            .associate { (contract, units) -> contract to BigDecimal(units) }
        return known(Network.STARKNET, balances.first(), held, catalogue)
    }

    private fun call(id: Int, method: String, params: String) =
        """{"jsonrpc":"2.0","id":$id,"method":"$method","params":[$params]}"""

    /** Each call's result, in the order asked: the answers of a batch may come in any order. */
    private fun results(reply: String, count: Int): List<Any> {
        val results = JSONArray(reply).objects().associate { answer ->
            answer.optJSONObject("error")?.let { error("a refusal: ${it.optString("message").take(SHOWN)}") }
            answer.getInt("id") to answer.get("result")
        }
        return (0 until count).map { checkNotNull(results[it]) { "no answer to a call" } }
    }

    /** The balances among [results], after the network's own id. */
    private fun balances(results: List<Any>): List<BigInteger> {
        check(results.first() == CHAIN) { "another network" }
        return results.drop(1).map { result ->
            check(result is JSONArray && result.length() == 2) { "a balance as ${result.toString().take(SHOWN)}" }
            number(result.getString(0)) + number(result.getString(1)).shiftLeft(HALF)
        }
    }

    /** Half of a balance: Starknet writes it as two numbers of [HALF] bits, the lower first. */
    private fun number(text: String): BigInteger {
        check(NUMBER.matches(text)) { "a number as ${text.take(SHOWN)}" }
        return BigInteger(text.removePrefix("0x"), HEX)
    }

    private companion object {
        const val ENDPOINT = "https://starknet-rpc.publicnode.com"
        const val HEX = 16
        const val HALF = 128
        const val SHOWN = 80

        /** «SN_MAIN», Starknet's main network. */
        const val CHAIN = "0x534e5f4d41494e"

        /** The contract of STRK, the network's own coin. */
        const val STRK = "0x4718f5a0fc34cc1af16a1cdee98ffb20c31f5cd61d6ab07201858f4287c938d"

        /** `balanceOf` in a call, and `balance_of`, the only name the token contracts of [SNAKE] (LINK) know it by. */
        const val BALANCE_OF = "0x2e4263afad30923c891518314c3c95dbe830a16874e8abc5777a9a20b54c76e"
        const val BALANCE_OF_SNAKE = "0x35a73cd311a05d46deda634c5ee045db92f811b4e74bca4437fcb5302b7af33"
        val SNAKE = setOf("0x60f47b96b525c1014fed595e87e98edc3ce0731627a0670e1804ee1a3ca0ee9")
        val NUMBER = Regex("0x\\p{XDigit}{1,32}")
    }
}
