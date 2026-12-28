package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What an address holds on the XRP Ledger. The recorded calls and answers are xrplcluster.com's own, of 2026-12-28,
 * about an address with six tokens and three it owes.
 */
class XrpReaderTest {
    /** Answers each call with the next of [replies], and keeps what was asked. */
    private class Node(private vararg val replies: String) : WalletTransport {
        val asked = mutableListOf<String>()

        override fun get(url: String): String = error("The XRP Ledger is read with POST, not $url")

        override fun post(url: String, json: String): String {
            assertEquals("https://xrplcluster.com/", url)
            asked += json
            return replies.getOrNull(asked.size - 1) ?: throw IOException("Not expected: $json")
        }
    }

    private fun reader(node: Node) = XrpReader(node, WalletSamples.catalogue)

    private fun info(drops: String = "\"5\"", account: String = HOLDER, more: String = SUCCESS) =
        """{"result":{"account_data":{"Account":"$account","Balance":$drops},$more}}"""

    private fun line(currency: String, issuer: String, balance: String) =
        """{"account":"$issuer","balance":"$balance","currency":"$currency"}"""

    private fun lines(vararg lines: String, account: String = HOLDER, more: String = SUCCESS) =
        """{"result":{"account":"$account","lines":[${lines.joinToString(",")}],$more}}"""

    /** The coin of the ledger with its reserve, two tokens known, four not, and none of the three it owes. */
    @Test fun readsXrpAndTheTokensIssuedToTheAddress() {
        val node = Node(WalletSamples.text("xrpl-info-reply.json"), WalletSamples.text("xrpl-lines-reply.json"))
        val reading = reader(node).read(HOLDER)

        assertEquals(
            listOf("XRP 3.456598", "SOLO 77.0037614023587", "RLUSD 6.519759574048486"),
            reading.holdings.map { "${it.coin.ticker} ${it.amount.toPlainString()}" },
        )
        assertEquals("$RLUSD.rMxCKbEDwqr76QuheSUMdEGf4B9xJ8m5De", reading.holdings.last().contract)
        assertEquals(4, reading.unlisted)
        val recorded = listOf("info", "lines").map { WalletSamples.text("xrpl-$it-request.json").trim() }
        assertEquals(recorded, node.asked)
    }

    /** A page that is not the last says where the next begins. */
    @Test fun readsEveryPageOfTokens() {
        val first = lines(line(RLUSD, ISSUER, "1e-3"), more = """"marker":"AB,0",$SUCCESS""")
        val second = lines(line("USD", ISSUER, "7"))
        val node = Node(info(), first, second)

        val reading = reader(node).read(HOLDER)

        assertEquals(BigDecimal("0.001"), reading.holdings[1].amount)
        assertEquals(1, reading.unlisted)
        val (one, two) = node.asked.drop(1)
        assertTrue(one, one.endsWith(""""limit":400}]}"""))
        assertTrue(two, two.endsWith(""""limit":400,"marker":"AB,0"}]}"""))
    }

    /** A marker that never ends is not followed for ever, and half the tokens are not told as all. */
    @Test fun tokensWithoutEndAreAnError() {
        val page = lines(line(RLUSD, ISSUER, "1"), more = """"marker":"AB,0",$SUCCESS""")
        val node = Node(info(), *Array(50) { page })
        assertThrows(IOException::class.java) { reader(node).read(HOLDER) }
        assertEquals(11, node.asked.size)
    }

    @Test fun anAddressNeverUsedHoldsNothing() {
        val node = Node(
            """{"result":{"account":"$HOLDER","error":"actNotFound","validated":true,"status":"error"}}""",
        )
        val nothing = Holding(Network.XRP.coin, BigDecimal("0.000000"))
        assertEquals(NetworkReading.Read(Network.XRP, listOf(nothing)), reader(node).read(HOLDER))
        assertEquals(1, node.asked.size)
    }

    @Test fun anAnswerThatMakesNoSenseIsAnError() {
        val other = "rEb8TK3gBgk5auZkwc6sHnwrGVJH8DuaLh"
        listOf(
            listOf(info(account = other)),
            listOf(info(drops = "\"-5\"")),
            listOf(info(drops = "\"1.5\"")),
            listOf(info(more = """"status":"success","validated":false""")),
            listOf("""{"result":{"error":"slowDown","status":"error"}}"""),
            listOf("""{"result":{"account":"$other","error":"actNotFound","status":"error"}}"""),
            listOf("{}"),
            listOf(info(), lines(account = other)),
            listOf(info(), lines(line(RLUSD, ISSUER, "many"))),
            listOf(info(), """{"result":{"error":"slowDown","status":"error"}}"""),
        ).forEach { replies ->
            // A good answer follows each: it is this one that fails, and not the lack of the next.
            val node = Node(*(replies + lines()).toTypedArray())
            assertThrows(replies.last(), IOException::class.java) { reader(node).read(HOLDER) }
        }
    }

    private companion object {
        const val HOLDER = "rG9YkYunZjMMrdosoFCCcpZceTfjugvB9q"
        const val ISSUER = "rMxCKbEDwqr76QuheSUMdEGf4B9xJ8m5De"
        const val RLUSD = "524C555344000000000000000000000000000000"
        const val SUCCESS = """"status":"success","validated":true"""
    }
}
