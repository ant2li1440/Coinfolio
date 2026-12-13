package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * What a Bitcoin address holds, read from mempool.space. The two recorded answers in `wallets/` are mempool.space's
 * own, fetched on 2026-12-13: the genesis block's address (received many times, never spent) and BIP-173's example
 * address (everything it received was spent).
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

    private fun bitcoin(amount: String) = Holding(Network.BITCOIN.coin, BigDecimal(amount))

    @Test fun readsWhatTheAddressReceivedMinusWhatItSpent() {
        val node = Node { recorded("mempool-address-genesis.json") }
        assertEquals(bitcoin("57.82561737"), BitcoinReader(node).read(GENESIS))
        assertEquals(listOf("https://mempool.space/api/address/$GENESIS"), node.asked)
    }

    @Test fun anAddressThatSpentEverythingHoldsNothing() {
        val node = Node { recorded("mempool-address-spent.json") }
        assertEquals(bitcoin("0.00000000"), BitcoinReader(node).read(SEGWIT))
        assertEquals(listOf("https://mempool.space/api/address/$SEGWIT"), node.asked)
    }

    @Test fun paymentsWaitingForABlockAreCounted() {
        val waiting = answer(chain = stats("100000", "0"), mempool = stats("5000", "30000"))
        assertEquals(bitcoin("0.00075000"), BitcoinReader(Node { waiting }).read(GENESIS))
        val received = answer(chain = stats("2100000000000000", "1"), mempool = stats("7", "0"))
        assertEquals(bitcoin("21000000.00000006"), BitcoinReader(Node { received }).read(GENESIS))
    }

    @Test fun amountsStayExactWhereADoubleWouldRoundThem() {
        // 2^53 + 1 satoshis: the first whole number a double cannot hold.
        val beyond = answer(chain = stats("9007199254740993", "0"))
        assertEquals(bitcoin("90071992.54740993"), BitcoinReader(Node { beyond }).read(GENESIS))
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
            assertThrows(reply, IOException::class.java) { BitcoinReader(Node { reply }).read(GENESIS) }
        }
    }

    @Test fun aFailedRequestIsPassedOn() {
        val failure = IOException("HTTP 429 from mempool.space")
        val thrown = assertThrows(IOException::class.java) { BitcoinReader(Node { throw failure }).read(GENESIS) }
        assertSame(failure, thrown)
    }

    private companion object {
        const val GENESIS = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        const val SEGWIT = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
    }
}
