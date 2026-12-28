package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.EarnKind
import java.io.IOException
import java.math.BigDecimal
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** What an address holds on Sui, read from its GraphQL service. The recorded answers are its own, of 2026-12-28. */
class SuiReaderTest {
    private fun read(vararg replies: String) = SuiReader(ScriptedNode(*replies), WalletSamples.catalogue).read(OWNER)

    private fun page(nodes: String, next: String? = null, address: String = OWNER) =
        """{"data":{"address":{"address":"$address","page":{"pageInfo":{"hasNextPage":${next != null},""" +
            """"endCursor":${next?.let { "\"$it\"" }}},"nodes":[$nodes]}}}}"""

    private fun coin(type: String, balance: String) = """{"coinType":{"repr":"$type"},"totalBalance":$balance}"""

    private fun stake(principal: String, pool: String = "0x1") =
        """{"contents":{"json":{"pool_id":"$pool","principal":$principal}}}"""

    /** 5.537274956 SUI free and 100.12 staked in ten stakes; three coins known here and four that are not. */
    @Test fun readsSuiWithTheStakedAndTheKnownCoins() {
        val node = ScriptedNode(WalletSamples.text("sui-coins-reply.json"), WalletSamples.text("sui-stakes-reply.json"))
        val reading = SuiReader(node, WalletSamples.catalogue).read(OWNER)

        assertEquals(
            listOf("SUI 105.657274956", "WAL 64.480131037", "HAEDAL 0.058880639", "HASUI 1.020101875"),
            reading.holdings.map { "${it.coin.ticker} ${it.amount.toPlainString()}" },
        )
        assertEquals(4, reading.unlisted)
        val stakes = requireNotNull(reading.stakes)
        assertEquals(BigDecimal("100.120000000"), stakes.parts.sumOf { it.amount })
        assertEquals(false, stakes.over)
        assertEquals(2, node.asked.size)
        node.asked.forEach {
            val body = JSONObject(it.removePrefix("POST https://graphql.mainnet.sui.io/graphql "))
            assertEquals(OWNER, body.getJSONObject("variables").getString("a"))
        }
        assertTrue("balances(first:50" in node.asked[0])
        assertTrue("0x3::staking_pool::StakedSui" in node.asked[1])
    }

    @Test fun anAddressNeverUsedHoldsNothing() {
        val nothing = Holding(Network.SUI.coin, BigDecimal("0.000000000"))
        assertEquals(NetworkReading.Read(Network.SUI, listOf(nothing)), read(page(""), page("")))
    }

    /** SUI is SUI with its zeros written or not; the next page is asked for from where the last one ended. */
    @Test fun readsEveryPageOfCoinsAndOfStakes() {
        val node = ScriptedNode(
            page(coin("0x2::sui::SUI", "\"1\""), next = "c1"),
            page(coin("0x${"2".padStart(64, '0')}::sui::SUI", "\"2\"") + "," + coin("0x5::a::A", "\"0\"")),
            page(stake("\"10\""), next = "s1"),
            page(stake("\"20\"", "0x2"), next = "s2"),
            page(stake("\"30\"")),
        )
        val reading = SuiReader(node, WalletSamples.catalogue).read(OWNER)

        assertEquals(listOf(Holding(Network.SUI.coin, BigDecimal("0.000000063"))), reading.holdings)
        assertEquals(0, reading.unlisted)
        val pools = listOf("0x1" to "0.000000040", "0x2" to "0.000000020")
            .map { (pool, amount) -> StakedPart(BigDecimal(amount), EarnKind.STAKING, pool) }
        assertEquals(StakeReading(pools, over = false), reading.stakes)
        val cursors = node.asked.map { JSONObject(it.substringAfter("graphql ")).getJSONObject("variables").opt("c") }
        assertEquals(listOf(JSONObject.NULL, "c1", JSONObject.NULL, "s1", "s2"), cursors)
    }

    /** A sum of the pages read would be less than what the address holds. */
    @Test fun morePagesThanAreReadAreAnError() {
        val twenty = Array(20) { page(coin("0x5::a::A$it", "\"1\""), next = "c$it") }
        assertThrows(IOException::class.java) { read(*twenty, page("")) }
        twenty[19] = page("")
        assertEquals(19, read(*twenty, page("")).unlisted)
    }

    @Test fun anAnswerThatMakesNoSenseIsAnError() {
        listOf(
            listOf(page("", address = "0x1"), page("")),
            listOf(page(coin("0x2::sui::SUI", "\"-1\"")), page("")),
            listOf(page(coin("0x2::sui::SUI", "\"1.5\"")), page("")),
            listOf("""{"errors":[{"message":"busy"}]}""", page("")),
            listOf("""{"data":null,"errors":[{"message":"busy"}]}""", page("")),
            listOf(page(""), page(stake("\"none\""))),
            listOf(page(""), page("""{"contents":null}""")),
        ).forEach { replies -> assertThrows("$replies", IOException::class.java) { read(*replies.toTypedArray()) } }
    }

    private companion object {
        const val OWNER = "0x2f7fe60029c6cea307f1b1ef07a42b6a41055b46c95379d5636143f7451b584e"
    }
}
