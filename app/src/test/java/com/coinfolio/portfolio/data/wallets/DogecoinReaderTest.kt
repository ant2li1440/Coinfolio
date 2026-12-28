package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** What a Dogecoin address holds, read from BlockCypher; the recorded answer is its own, fetched on 2026-12-28. */
class DogecoinReaderTest {
    private class Node(private val reply: String) : WalletTransport {
        val asked = mutableListOf<String>()

        override fun get(url: String): String = reply.also { asked += url }

        override fun post(url: String, json: String): String = error("Dogecoin is read with GET, not $url")
    }

    private fun answer(balance: String, address: String = PARTY) =
        """{"address":"$address","balance":7,"unconfirmed_balance":-2,"final_balance":$balance}"""

    @Test fun readsTheBalance() {
        val node = Node(WalletSamples.text("blockcypher-doge.json"))
        val expected = Holding(Network.DOGECOIN.coin, BigDecimal("1854588280.15196707"))
        assertEquals(expected, DogecoinReader(node).read(PARTY))
        assertEquals(listOf("https://api.blockcypher.com/v1/doge/main/addrs/$PARTY/balance"), node.asked)
    }

    @Test fun paymentsWaitingForABlockAreCounted() {
        val holding = DogecoinReader(Node(answer("5"))).read(PARTY)
        assertEquals(Holding(Network.DOGECOIN.coin, BigDecimal("0.00000005")), holding)
    }

    @Test fun anAnswerThatMakesNoSenseIsAnError() {
        listOf(
            answer("5", address = "D5ERdEN1gsouFSs7zsq7VYJxyWP6dP28H1"),
            answer("-5"),
            answer("1.5"),
            answer("\"5\""),
            """{"error":"Address not valid"}""",
            "<html>",
        ).forEach { reply ->
            assertThrows(reply, IOException::class.java) { DogecoinReader(Node(reply)).read(PARTY) }
        }
    }

    private companion object {
        const val PARTY = "DDogepartyxxxxxxxxxxxxxxxxxxw1dfzr"
    }
}
