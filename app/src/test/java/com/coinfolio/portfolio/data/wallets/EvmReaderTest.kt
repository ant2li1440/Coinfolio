package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What an address holds on Ethereum, Arbitrum, Base and BNB Smart Chain, read from each network's public node. The
 * recorded answers in `wallets/` are the nodes' own, fetched on 2026-12-13 for the well-known burn address
 * 0x…dEaD, together with the batches they answered (`rpc-*-dead-request.json`). The expected amounts were worked
 * out from those answers by a separate script, not by this code.
 */
class EvmReaderTest {
    private class Node(private val reply: () -> String) : WalletTransport {
        val asked = mutableListOf<Pair<String, String>>()

        override fun get(url: String): String = error("Ethereum-like networks are read with POST, not GET $url")

        override fun post(url: String, json: String): String {
            asked += url to json
            return reply()
        }
    }

    private fun recorded(name: String): String {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("wallets/$name"))
        return stream.bufferedReader().use { it.readText() }
    }

    private fun shown(holdings: List<Holding>) = holdings.map { "${it.coin.ticker} ${it.amount.toPlainString()}" }

    private fun readsAsRecorded(network: Network, name: String, url: String, expected: List<String>) {
        val node = Node { recorded("rpc-$name-dead-reply.json") }
        val holdings = EvmReader(node).read(network, DEAD)
        assertEquals(network.name, expected, shown(holdings))
        assertEquals(network.name, listOf(network.coin) + Tokens.of(network).map { it.coin }, holdings.map { it.coin })
        assertEquals(network.name, listOf(null) + Tokens.of(network).map { it.contract }, holdings.map { it.contract })
        assertEquals(network.name, listOf(url to recorded("rpc-$name-dead-request.json").trim()), node.asked)
    }

    @Test fun readsTheCoinAndEveryListedTokenOnEthereum() {
        readsAsRecorded(Network.ETHEREUM, "eth", "https://ethereum-rpc.publicnode.com", ETHEREUM)
    }

    @Test fun readsArbitrumBaseAndBnbSmartChainFromTheirOwnNodes() {
        readsAsRecorded(Network.ARBITRUM, "arb", "https://arb1.arbitrum.io/rpc", ARBITRUM)
        readsAsRecorded(Network.BASE, "base", "https://mainnet.base.org", BASE)
        readsAsRecorded(Network.BSC, "bsc", "https://bsc-dataseed.bnbchain.org", BSC)
    }

    @Test fun answersOfABatchMayComeInAnyOrder() {
        val answers = JSONArray(recorded("rpc-eth-dead-reply.json"))
        val reversed = JSONArray((answers.length() - 1 downTo 0).map { answers.get(it) }).toString()
        assertEquals(ETHEREUM, shown(EvmReader(Node { reversed }).read(Network.ETHEREUM, DEAD)))
    }

    @Test fun aNodeOfAnotherNetworkIsNotBelieved() {
        val arbitrum = recorded("rpc-arb-dead-reply.json")
        val bsc = recorded("rpc-bsc-dead-reply.json")
        val ethereum = recorded("rpc-eth-dead-reply.json")
        listOf(
            Network.ETHEREUM to arbitrum,
            Network.BASE to bsc,
            Network.BSC to ethereum,
        ).forEach { (network, reply) ->
            val failure = assertThrows(network.name, IOException::class.java) {
                EvmReader(Node { reply }).read(network, DEAD)
            }
            assertTrue(failure.message, failure.message.orEmpty().contains("another network"))
        }
    }

    @Test fun anErrorFromTheNodeIsAnErrorThatSaysWhatTheNodeSaid() {
        val reply = recorded("rpc-eth-errors-reply.json")
        val failure = assertThrows(IOException::class.java) { EvmReader(Node { reply }).read(Network.ETHEREUM, DEAD) }
        assertTrue(failure.message, failure.message.orEmpty().contains("Invalid params"))
    }

    @Test fun anAnswerThatMakesNoSenseIsAnError() {
        val good = recorded("rpc-eth-dead-reply.json")
        val usdt = """"result":"0x0000000000000000000000000000000000000000000000000000000658fdb4c1""""
        val balance = """"result":"0x2ad60af91197b2a4235""""
        assertEquals(1, good.split(usdt).size - 1)
        assertEquals(1, good.split(balance).size - 1)
        listOf(
            good.replace(usdt, """"result":"0x""""),
            good.replace(usdt, """"result":"0x658fdb4c1""""),
            good.replace(usdt, usdt.replace("0x0", "0x00")),
            good.replace(usdt, usdt.replace("c1\"", "g1\"")),
            good.replace(usdt, """"result":null"""),
            good.replace(balance, """"result":"0x""""),
            good.replace(balance, """"result":"2ad60af91197b2a4235""""),
            good.replace(balance, """"result":"0x$SIXTY_FIVE_DIGITS""""),
            good.replace(balance, """"result":12642"""),
            good.replace(""",{"jsonrpc":"2.0","id":8,""", """,{"jsonrpc":"2.0","id":9,"""),
            good.substringBefore(""",{"jsonrpc":"2.0","id":8,""") + "]",
            """{"jsonrpc":"2.0","id":null,"error":{"code":-32600,"message":"Invalid request"}}""",
            "[]",
            "<html>Too many requests</html>",
            "",
        ).forEach { reply ->
            assertThrows(reply, IOException::class.java) { EvmReader(Node { reply }).read(Network.ETHEREUM, DEAD) }
        }
    }

    @Test fun aFailedRequestIsPassedOn() {
        val refused = IOException("HTTP 429 from ethereum-rpc.publicnode.com")
        val failure = assertThrows(IOException::class.java) {
            EvmReader(Node { throw refused }).read(Network.ETHEREUM, DEAD)
        }
        assertSame(refused, failure)
    }

    @Test fun onlyEthereumLikeNetworksAndAddressesAreRead() {
        val node = Node { error("No node is asked") }
        assertThrows(IllegalArgumentException::class.java) { EvmReader(node).read(Network.BITCOIN, DEAD) }
        assertThrows(IllegalArgumentException::class.java) { EvmReader(node).read(Network.SOLANA, DEAD) }
        assertThrows(IllegalArgumentException::class.java) {
            EvmReader(node).read(Network.ETHEREUM, "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa")
        }
        assertThrows(IllegalArgumentException::class.java) { EvmReader(node).read(Network.ETHEREUM, DEAD + "0") }
        assertEquals(emptyList<Pair<String, String>>(), node.asked)
    }

    private companion object {
        const val DEAD = "0x000000000000000000000000000000000000dEaD"
        const val SIXTY_FIVE_DIGITS = "11111111111111111111111111111111111111111111111111111111111111111"
        val ETHEREUM = listOf(
            "ETH 12642.986637178234880565",
            "USDT 27262.825665",
            "USDC 57662.888391",
            "DAI 7746.209639451449990033",
            "WBTC 0.01924084",
            "cbBTC 0.00000000",
            "WETH 280.459697465685568988",
            "LINK 110.650899953747102145",
        )
        val ARBITRUM = listOf(
            "ETH 3.661994940351416459",
            "USDT0 300.206897",
            "USDC 645.870093",
            "USDC.e 247.293081",
            "DAI 1.442988676905962112",
            "WBTC 0.00148489",
            "cbBTC 0.00000000",
            "WETH 0.005905715749054209",
            "ARB 1539.906560047081301583",
            "LINK 0.032075594701644848",
        )
        val BASE = listOf(
            "ETH 4.618287774065710922",
            "USDC 26268.073739",
            "USDT 17.170580",
            "DAI 1.083317224903598865",
            "cbBTC 0.00009729",
            "WETH 4.033506117375440608",
            "LINK 0.010872366515663246",
        )
        val BSC = listOf(
            "BNB 18149561.173019693796905949",
            "USDT 315283.194338787831217751",
            "USDC 2058.670149152564976432",
            "ETH 16.115758450558489025",
            "BTCB 7.076198905777469442",
            "WBNB 27.034901869291889939",
            "LINK 29834.967934001823422377",
        )
    }
}
