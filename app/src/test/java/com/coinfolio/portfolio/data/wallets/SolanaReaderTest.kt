package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What an address holds on Solana, read from Solana's public node. The recorded answers in `wallets/` are the node's
 * own, fetched on 2026-12-13 for the incinerator address 1nc1nerator1…1, one call at a time, together with the calls
 * they answered (`sol-incinerator-*-request.json`, made by a separate script). Where a test needs an amount the
 * recordings do not have, it changes the one number in a recorded answer. `sol-refused-reply.json` is, as written, the
 * first answer of a batch of the same calls that the node refused on 2026-12-13.
 */
class SolanaReaderTest {
    /** Answers each call with the reply [replies] gives for the call's name; the names follow [CALLS]. */
    private class Node(private val replies: (String) -> String) : WalletTransport {
        val asked = mutableListOf<Pair<String, String>>()

        override fun get(url: String): String = error("Solana is read with POST, not GET $url")

        override fun post(url: String, json: String): String {
            asked += url to json
            val id = requireNotNull(ID.find(json)).groupValues[1].toInt()
            return replies(CALLS[id])
        }
    }

    private fun recorded(name: String): String {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("wallets/$name"))
        return stream.bufferedReader().use { it.readText() }
    }

    private fun reply(call: String) = recorded("sol-incinerator-$call-reply.json")

    /** The recorded replies, with [call]'s reply changed by [change]. */
    private fun node(call: String = "", change: (String) -> String = { it }) =
        Node { if (it == call) change(reply(it)) else reply(it) }

    private fun shown(holdings: List<Holding>) = holdings.map { "${it.coin.ticker} ${it.amount.toPlainString()}" }

    @Test fun readsSolAndEveryListedTokenOneCallAtATime() {
        val node = node()
        val holdings = SolanaReader(node).read(INCINERATOR)
        val expected = listOf("SOL 0.000000000", "USDC 10.000000", "USDT 0.000000", "JUP 0.000000", "BONK 0.32877")
        assertEquals(expected, shown(holdings))
        assertEquals(listOf(Network.SOLANA.coin) + Tokens.of(Network.SOLANA).map { it.coin }, holdings.map { it.coin })
        assertEquals(listOf(null) + Tokens.of(Network.SOLANA).map { it.contract }, holdings.map { it.contract })
        val calls = CALLS.map { recorded("sol-incinerator-$it-request.json").trim() }
        assertEquals(calls.map { "https://api.mainnet-beta.solana.com" to it }, node.asked)
    }

    @Test fun amountsAreExactAndAllAccountsOfATokenAreCounted() {
        val sol = node("balance") { it.replace(""""value":0}""", """"value":1234567890123456789}""") }
        assertEquals("SOL 1234567890.123456789", shown(SolanaReader(sol).read(INCINERATOR)).first())
        val twoAccounts = node("usdc") { recordedReply ->
            val account = recordedReply.substringAfter(""""value":[""").substringBeforeLast("]}")
            recordedReply.replace(account, "$account,${account.replace("\"10000000\"", "\"2500001\"")}")
        }
        assertEquals("USDC 12.500001", shown(SolanaReader(twoAccounts).read(INCINERATOR))[1])
        val none = node("bonk") { it.substringBefore(""""value":[""") + """"value":[]},"id":4}""" }
        assertEquals("BONK 0.00000", shown(SolanaReader(none).read(INCINERATOR))[4])
    }

    @Test fun aRefusalFromTheNodeIsAnErrorThatSaysWhatTheNodeSaid() {
        val node = node("balance") { recorded("sol-refused-reply.json") }
        val failure = assertThrows(IOException::class.java) { SolanaReader(node).read(INCINERATOR) }
        assertTrue(failure.message, failure.message.orEmpty().contains("Too many requests"))
    }

    @Test fun anAnswerThatMakesNoSenseIsAnError() {
        val usdcOwner = """"owner":"$INCINERATOR""""
        listOf(
            "balance" to { answer: String -> answer.replace(""""value":0}""", """"value":"0"}""") },
            "balance" to { answer: String -> answer.replace(""""value":0}""", """"value":-1}""") },
            "balance" to { answer: String -> answer.replace(""""value":0}""", """"value":1.5}""") },
            "balance" to { answer: String -> answer.replace(""""value":0}""", """"value":null}""") },
            "balance" to { answer: String -> answer.replace(""","value":0}""", "}") },
            "balance" to { answer: String -> answer.replace(""""id":0}""", """"id":7}""") },
            "usdc" to { answer: String -> answer.replace(MINT_USDC, MINT_USDT) },
            "usdc" to { answer: String -> answer.replace(usdcOwner, """"owner":"$OTHER_OWNER"""") },
            "usdc" to { answer: String -> answer.replace(""""decimals":6""", """"decimals":9""") },
            "usdc" to { answer: String -> answer.replace(""""amount":"10000000"""", """"amount":10000000""") },
            "usdc" to { answer: String -> answer.replace(""""amount":"10000000"""", """"amount":"-10000000"""") },
            "usdc" to { answer: String -> answer.substringBefore(""""value":[""") + """"value":null},"id":1}""" },
            "usdc" to { answer: String -> answer.replace(""""tokenAmount":""", """"amountOfToken":""") },
            "jup" to { _: String -> "<html>Too many requests</html>" },
            "jup" to { _: String -> "" },
            "bonk" to { answer: String -> "[$answer]" },
        ).forEach { (call, change) ->
            val node = node(call, change)
            assertThrows("$call: ${change(reply(call))}", IOException::class.java) {
                SolanaReader(node).read(INCINERATOR)
            }
        }
    }

    @Test fun eachChangedReplyAboveChangesTheRecordedOne() {
        val usdc = reply("usdc")
        listOf(MINT_USDC, """"owner":"$INCINERATOR"""", """"decimals":6""", """"amount":"10000000"""", """"value":[""")
            .forEach { assertEquals(it, 1, usdc.split(it).size - 1) }
        listOf(""""value":0}""", """"id":0}""").forEach { assertEquals(it, 1, reply("balance").split(it).size - 1) }
    }

    @Test fun aFailedRequestIsPassedOn() {
        val refused = IOException("HTTP 429 from api.mainnet-beta.solana.com")
        val failure = assertThrows(IOException::class.java) { SolanaReader(Node { throw refused }).read(INCINERATOR) }
        assertSame(refused, failure)
    }

    @Test fun onlyASolanaAddressIsRead() {
        val node = Node { error("No node is asked") }
        listOf(
            "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa",
            "0x000000000000000000000000000000000000dEaD",
            "1nc1nerator1111111111111111111111111111111",
            " $INCINERATOR",
        ).forEach { address ->
            assertThrows(address, IllegalArgumentException::class.java) { SolanaReader(node).read(address) }
        }
        assertEquals(emptyList<Pair<String, String>>(), node.asked)
    }

    private companion object {
        const val INCINERATOR = "1nc1nerator11111111111111111111111111111111"
        const val OTHER_OWNER = "So11111111111111111111111111111111111111112"
        const val MINT_USDC = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
        const val MINT_USDT = "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB"
        val CALLS = listOf("balance", "usdc", "usdt", "jup", "bonk")
        val ID = Regex(""""id":(\d+)""")
    }
}
