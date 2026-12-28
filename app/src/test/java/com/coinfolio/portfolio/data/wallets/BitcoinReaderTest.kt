package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * What a Bitcoin or Litecoin address holds, read from their explorers. The recorded answers in `wallets/` are the
 * explorers' own: mempool.space's, fetched on 2026-12-13, for the genesis block's address (received many times, never
 * spent) and BIP-173's example address (everything it received was spent); litecoinspace.org's, fetched on 2026-12-28.
 */
class BitcoinReaderTest {
    private class Node(private val reply: () -> String) : WalletTransport {
        val asked = mutableListOf<String>()

        override fun get(url: String): String {
            asked += url
            return reply()
        }

        override fun post(url: String, json: String): String = error("Bitcoin is read with GET, not $url")
    }

    private fun recorded(name: String): String {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("wallets/$name"))
        return stream.bufferedReader().use { it.readText() }
    }

    private fun stats(funded: String, spent: String) =
        """{"funded_txo_count":1,"funded_txo_sum":$funded,"spent_txo_count":1,"spent_txo_sum":$spent,"tx_count":2}"""

    private fun answer(address: String = GENESIS, chain: String = stats("0", "0"), mempool: String = stats("0", "0")) =
        """{"address":"$address","chain_stats":$chain,"mempool_stats":$mempool}"""

    /** What the genesis block's address holds, as [node] answers. */
    private fun genesis(node: Node) = BitcoinReader(node).read(Network.BITCOIN, GENESIS)

    private fun bitcoin(amount: String) = Holding(Network.BITCOIN.coin, BigDecimal(amount))

    @Test fun readsWhatTheAddressReceivedMinusWhatItSpent() {
        val node = Node { recorded("mempool-address-genesis.json") }
        assertEquals(bitcoin("57.82561737"), genesis(node))
        assertEquals(listOf("https://mempool.space/api/address/$GENESIS"), node.asked)
    }

    @Test fun aLitecoinAddressIsReadFromLitecoinsExplorer() {
        val node = Node { recorded("litecoinspace-address.json") }
        val expected = Holding(Network.LITECOIN.coin, BigDecimal("0.03217570"))
        assertEquals(expected, BitcoinReader(node).read(Network.LITECOIN, LITECOIN))
        assertEquals(listOf("https://litecoinspace.org/api/address/$LITECOIN"), node.asked)
        assertThrows(IllegalArgumentException::class.java) { BitcoinReader(node).read(Network.DOGECOIN, LITECOIN) }
    }

    @Test fun anAddressThatSpentEverythingHoldsNothing() {
        val node = Node { recorded("mempool-address-spent.json") }
        assertEquals(bitcoin("0.00000000"), BitcoinReader(node).read(Network.BITCOIN, SEGWIT))
        assertEquals(listOf("https://mempool.space/api/address/$SEGWIT"), node.asked)
    }

    @Test fun paymentsWaitingForABlockAreCounted() {
        val waiting = answer(chain = stats("100000", "0"), mempool = stats("5000", "30000"))
        assertEquals(bitcoin("0.00075000"), genesis(Node { waiting }))
        val received = answer(chain = stats("2100000000000000", "1"), mempool = stats("7", "0"))
        assertEquals(bitcoin("21000000.00000006"), genesis(Node { received }))
    }

    @Test fun amountsStayExactWhereADoubleWouldRoundThem() {
        // 2^53 + 1 satoshis: the first whole number a double cannot hold.
        val beyond = answer(chain = stats("9007199254740993", "0"))
        assertEquals(bitcoin("90071992.54740993"), genesis(Node { beyond }))
    }

    @Test fun anAnswerThatMakesNoSenseIsAnError() {
        listOf(
            answer(address = SEGWIT),
            """{"address":"$GENESIS","chain_stats":${stats("5", "0")}}""",
            answer(chain = stats("12.5", "0")),
            answer(chain = stats("-5", "0")),
            answer(chain = stats("1e3", "0")),
            answer(chain = stats("\"500\"", "0")),
            answer(chain = stats("null", "0")),
            answer(chain = stats("100", "50"), mempool = stats("0", "51")),
            "{}",
            "[]",
            "<html>Too many requests</html>",
            "",
        ).forEach { reply ->
            assertThrows(reply, IOException::class.java) { genesis(Node { reply }) }
        }
    }

    @Test fun aFailedRequestIsPassedOn() {
        val failure = IOException("HTTP 429 from mempool.space")
        val thrown = assertThrows(IOException::class.java) { genesis(Node { throw failure }) }
        assertSame(failure, thrown)
    }

    private companion object {
        const val GENESIS = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        const val LITECOIN = "ltc1qg42tkwuuxefutzxezdkdel39gfstuap288mfea"
        const val SEGWIT = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
    }
}
