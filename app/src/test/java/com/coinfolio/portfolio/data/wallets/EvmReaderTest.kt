package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What an address holds on Ethereum and the networks like it, read from each network's public node. The recorded
 * answers in `wallets/` are the nodes' own, fetched on 2026-12-28 for the well-known burn address 0x…dEaD, together
 * with the batches they answered (`rpc-*-dead-request.json`, made by a separate script). The expected amounts were
 * worked out from those answers by that script, not by this code.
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

    private fun reader(reply: () -> String) = EvmReader(Node(reply), WalletSamples.catalogue)

    private fun shown(holdings: List<Holding>) = holdings.map { "${it.coin.ticker} ${it.amount.toPlainString()}" }

    /** Each network's coin and the tokens held there, in the catalogue's order; tokens not held are left out. */
    @Test fun readsTheCoinAndEveryHeldTokenOnEachNetworkFromItsOwnNode() {
        assertEquals(Network.of(AddressKind.EVM), WalletSamples.EVM.map { it.network })
        for (sample in WalletSamples.EVM) {
            val name = sample.network.name
            val node = Node { sample.reply }

            val holdings = EvmReader(node, WalletSamples.catalogue).read(sample.network, DEAD)

            assertEquals(name, HELD.getValue(sample.network), shown(holdings))
            assertEquals(name, listOf(sample.url to sample.request), node.asked)
            assertEquals(name, sample.network.coin, holdings.first().coin)
            assertNull(name, holdings.first().contract)
            val known = WalletSamples.catalogue.of(sample.network)
            assertEquals(name, holdings.drop(1), holdings.drop(1).sortedBy { h -> known.indexOfFirst { h.isOf(it) } })
            assertTrue(name, holdings.drop(1).all { h -> known.any { h.isOf(it) } })
        }
    }

    private fun Holding.isOf(token: Token) = contract == token.contract && coin == token.coin

    /** Two tokens may call themselves alike: each keeps its contract and its price. */
    @Test fun tokensOfOneTickerAreToldApartByTheirContract() {
        val base = WalletSamples.EVM.single { it.network == Network.BASE }
        val alike = reader { base.reply }.read(Network.BASE, DEAD).filter { it.coin.ticker == "AERO" }
        assertEquals(2, alike.size)
        assertEquals(2, alike.distinctBy { it.contract }.size)
        assertEquals(2, alike.distinctBy { it.coin.priceId }.size)
    }

    @Test fun anAddressWithNothingShowsTheNetworksCoinAlone() {
        val empty = sample.reply.replace(BALANCE_WRITTEN, """"result":"0x0"""")
            .replace(Regex("0x\\p{XDigit}{128,}")) { it.value.take(2 + 128) + "0".repeat(it.value.length - 130) }
        val holdings = reader { empty }.read(Network.ETHEREUM, DEAD)
        assertEquals(listOf("ETH 0.000000000000000000"), shown(holdings))
    }

    @Test fun answersOfABatchMayComeInAnyOrder() {
        val answers = JSONArray(sample.reply)
        val reversed = JSONArray((answers.length() - 1 downTo 0).map { answers.get(it) }).toString()
        val holdings = reader { reversed }.read(Network.ETHEREUM, DEAD)
        assertEquals(HELD.getValue(Network.ETHEREUM), shown(holdings))
    }

    @Test fun aNodeOfAnotherNetworkIsNotBelieved() {
        WalletSamples.EVM.forEachIndexed { index, sample ->
            val other = WalletSamples.EVM[(index + 1) % WalletSamples.EVM.size]
            val failure = assertThrows(sample.network.name, IOException::class.java) {
                reader { other.reply }.read(sample.network, DEAD)
            }
            assertTrue(failure.message, failure.message.orEmpty().contains("another network"))
        }
    }

    @Test fun anErrorFromTheNodeIsAnErrorThatSaysWhatTheNodeSaid() {
        val reply = WalletSamples.text("rpc-eth-errors-reply.json")
        val failure = assertThrows(IOException::class.java) { reader { reply }.read(Network.ETHEREUM, DEAD) }
        assertTrue(failure.message, failure.message.orEmpty().contains("Invalid params"))
    }

    @Test fun anAnswerThatMakesNoSenseIsAnError() {
        val good = sample.reply
        val balances = requireNotNull(Regex(""""result":"0x(\p{XDigit}{128,})"""").find(good)).groupValues[1]
        assertEquals(1, good.split(BALANCE_WRITTEN).size - 1)
        assertEquals(1, good.split(""""id":2""").size - 1)
        listOf(
            good.replace("0x$balances", "0x"),
            good.replace(balances, balances.dropLast(1)),
            good.replace(balances, balances.dropLast(64)),
            good.replace(balances, balances + "0".repeat(64)),
            good.replace(balances, balances.dropLast(1) + "g"),
            good.replace(balances, "0".repeat(62) + "40" + balances.drop(64)),
            good.replace(balances, balances.replaceRange(126, 128, "01")),
            good.replace(""""0x$balances"""", "null"),
            good.replace(BALANCE_WRITTEN, """"result":"0x""""),
            good.replace(BALANCE_WRITTEN, BALANCE_WRITTEN.replace("0x", "")),
            good.replace(BALANCE_WRITTEN, """"result":"0x$SIXTY_FIVE_DIGITS""""),
            good.replace(BALANCE_WRITTEN, """"result":12642"""),
            good.replace(""""id":2""", """"id":3"""),
            good.substringBefore(""",{"jsonrpc":"2.0","id":2""") + "]",
            """{"jsonrpc":"2.0","id":null,"error":{"code":-32600,"message":"Invalid request"}}""",
            "[]",
            "<html>Too many requests</html>",
            "",
        ).forEach { reply ->
            assertNotEquals(good, reply)
            assertThrows(reply, IOException::class.java) { reader { reply }.read(Network.ETHEREUM, DEAD) }
        }
    }

    @Test fun aFailedRequestIsPassedOn() {
        val refused = IOException("HTTP 429 from ethereum-rpc.publicnode.com")
        val failure = assertThrows(IOException::class.java) {
            reader { throw refused }.read(Network.ETHEREUM, DEAD)
        }
        assertSame(refused, failure)
    }

    @Test fun onlyEthereumLikeNetworksAndAddressesAreRead() {
        val node = Node { error("No node is asked") }
        val reader = EvmReader(node, WalletSamples.catalogue)
        assertThrows(IllegalArgumentException::class.java) { reader.read(Network.BITCOIN, DEAD) }
        assertThrows(IllegalArgumentException::class.java) { reader.read(Network.SOLANA, DEAD) }
        assertThrows(IllegalArgumentException::class.java) {
            reader.read(Network.ETHEREUM, "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa")
        }
        assertThrows(IllegalArgumentException::class.java) { reader.read(Network.ETHEREUM, DEAD + "0") }
        assertEquals(emptyList<Pair<String, String>>(), node.asked)
    }

    private companion object {
        const val DEAD = "0x000000000000000000000000000000000000dEaD"
        const val SIXTY_FIVE_DIGITS = "11111111111111111111111111111111111111111111111111111111111111111"

        /** The burn address's ether in Ethereum's recorded answer. */
        const val BALANCE_WRITTEN = """"result":"0x2ad6487d26de768315e""""
        val sample = WalletSamples.EVM.first()

        /** What the burn address held on each network, tokens it did not hold left out. */
        val HELD = mapOf(
            Network.ETHEREUM to listOf(
                "ETH 12643.263680386167222622",
                "USDT 27264.714152",
                "USDC 57710.633247",
                "DAI 7747.193439451449990033",
                "WBTC 0.01924831",
                "WETH 280.459697565685568988",
                "LINK 110.650899953747102145",
                "UNI 116379734.570284419384868879",
                "SHIB 49792029438.553875979298226265",
                "PEPE 6917565768445.135563345172327580",
            ),
            Network.ARBITRUM to listOf(
                "ETH 3.716364308160671205",
                "USDT0 301.210486",
                "USDC 647.867483",
                "USDC.e 247.293081",
                "DAI 1.442988676905962112",
                "WBTC 0.00148490",
                "WETH 0.005905715749054209",
                "ARB 1539.906560095445389672",
                "LINK 0.032075594701644848",
                "PENDLE 0.028297658654391390",
                "GMX 0.021329315280752568",
            ),
            Network.BASE to listOf(
                "ETH 4.634825355680671716",
                "USDC 26300.061140",
                "USDT 17.170580",
                "DAI 1.148273865315784893",
                "cbBTC 0.00010076",
                "WETH 4.033566078958058823",
                "LINK 0.014385380997867026",
                "AERO 0.002611297522206603",
                "VIRTUAL 3.447162289538358456",
                "AERO 2001.288338063004153392",
            ),
            Network.BSC to listOf(
                "BNB 18150405.468598445311162448",
                "USDT 315694.606407156383295303",
                "USDC 2065.159008225088474088",
                "ETH 16.115825506224274351",
                "BTCB 7.076574151890101078",
                "WBNB 27.035084127477066359",
                "LINK 29834.967934001823422377",
                "CAKE 5823005030.010724406427078674",
            ),
            Network.POLYGON to listOf(
                "POL 26100.348859007899675812",
                "USDC 1335.860920",
                "LINK 2.695468615362886459",
            ),
            Network.OPTIMISM to listOf(
                "ETH 0.313300717875004753",
                "USDC 16.211608",
                "LINK 2.897164001171612799",
                "USDE 0.004363000000000000",
                "UNI 0.000100000000000000",
            ),
            Network.AVALANCHE to listOf(
                "AVAX 100.161645378436648878",
                "USDT 218.564248",
                "USDC 765.877568",
                "LINK 0.234407198625100706",
            ),
            Network.LINEA to listOf(
                "ETH 0.009188085232985340",
                "CAKE 0.000047981903478130",
                "FRXUSD 0.000853391404253239",
                "MUSD 0.030321",
            ),
            Network.ZKSYNC to listOf(
                "ETH 0.000000000000000000",
                "USDC 7.224418",
                "CAKE 0.000034069498947285",
            ),
        )
    }
}
