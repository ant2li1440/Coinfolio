package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.EarnKind
import java.io.IOException
import java.math.BigDecimal
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** What an address holds on Aptos, read from Aptos Labs. The recorded answers are its own, of 2026-12-28. */
class AptosReaderTest {
    private fun read(vararg replies: String) = AptosReader(ScriptedNode(*replies), WalletSamples.catalogue).read(OWNER)

    private fun rows(vararg rows: String) = """{"data":{"rows":[${rows.joinToString(",")}]}}"""

    private fun coin(type: String, amount: String) = """{"owner":"$OWNER","asset_type":"$type","amount":$amount}"""

    private fun pool(address: String) = """{"owner":"$OWNER","pool_address":"$address"}"""

    private fun part(amount: String, kind: EarnKind, pool: String) = StakedPart(BigDecimal(amount), kind, pool)

    private fun apt(amount: String) = Holding(Network.APTOS.coin, BigDecimal(amount))

    /** 0.92781993 APT free and 13.15617844 delegated; CAKE, and three coins not known here. */
    @Test fun readsAptWithTheDelegatedAndTheKnownCoins() {
        val names = listOf("aptos-coins-reply", "aptos-pools-reply", "aptos-stake-reply")
        val node = ScriptedNode(*names.map { WalletSamples.text("$it.json") }.toTypedArray())
        val reading = AptosReader(node, WalletSamples.catalogue).read(OWNER)

        val cake = "0x159df6b7689437016108a019fd5bef736bac692b6d4a1f10c941f6fbb9a74ca6::oft::CakeOFT"
        val expected = listOf(
            apt("14.08399837"),
            Holding(Coin("CAKE", "pancakeswap-token", 8), BigDecimal("0.06239957"), cake),
        )
        val pool = "0x06099edbe54f242bad50020dfd67646b1e46282999483e7064e70f02f7ea3c15"
        val staked = StakeReading(listOf(part("13.15617844", EarnKind.STAKING, pool)), over = false)
        assertEquals(NetworkReading.Read(Network.APTOS, expected, unlisted = 3, stakes = staked), reading)
        assertEquals(expected, reading.held)

        val view = JSONObject(node.asked[2].removePrefix("POST https://api.mainnet.aptoslabs.com/v1/view "))
        assertEquals("0x1::delegation_pool::get_stake", view.getString("function"))
        assertEquals(JSONArray(listOf(pool, OWNER)).toString(), view.getJSONArray("arguments").toString())
    }

    /** APT is written in two ways, both the same coin; a stake at work, withdrawn and waiting is all the owner's. */
    @Test fun addsUpEveryAptOfTheAddress() {
        val coins = rows(coin("0x1::aptos_coin::AptosCoin", "1"), coin("0x000a", "20"))
        val reading = read(coins, rows(pool("0x1"), pool("0x2")), """["100","1000","10000"]""", """["5","0","0"]""")
        val parts = listOf(
            part("0.00000100", EarnKind.STAKING, "0x1"), part("0.00001000", EarnKind.RETURNED, "0x1"),
            part("0.00010000", EarnKind.ENDING, "0x1"), part("0.00000005", EarnKind.STAKING, "0x2"),
        )
        val staked = StakeReading(parts, over = false)
        assertEquals(NetworkReading.Read(Network.APTOS, listOf(apt("0.00011126")), stakes = staked), reading)
    }

    @Test fun anAddressNeverUsedHoldsNothing() =
        assertEquals(NetworkReading.Read(Network.APTOS, listOf(apt("0.00000000"))), read(rows(), rows()))

    /** A coin may be kept in several places, and a worthless one in numbers no phone writes exactly. */
    @Test fun readsEveryPageOfCoins() {
        val first = rows(*Array(100) { coin("0x${it + 100}::c::C", "18446744073709551615") })
        val node = ScriptedNode(first, rows(coin(USDT, "2000000"), coin(USDT, "500000")), rows())
        val reading = AptosReader(node, WalletSamples.catalogue).read(OWNER)

        assertEquals(100, reading.unlisted)
        assertEquals(BigDecimal("2.500000"), reading.holdings.last().amount)
        val asked = node.asked.map { JSONObject(it.substringAfter("graphql ")).getJSONObject("variables") }
        val offsets = asked.map { it.getInt("n") }
        assertEquals(listOf(0, 100, 0), offsets)
    }

    @Test fun anAnswerThatMakesNoSenseIsAnError() {
        val other = OWNER.replace("0x7", "0x8")
        listOf(
            listOf(rows(coin("0xa", "1")).replace(OWNER, other), rows()),
            listOf(rows(coin("0xa", "-1")), rows()),
            listOf(rows(coin("0xa", "1.5")), rows()),
            listOf(rows(coin("0xa", "\"1\"")), rows()),
            listOf("""{"errors":[{"message":"busy"}]}""", rows()),
            listOf(rows(), rows(pool("0x1")).replace(OWNER, other)),
            listOf(rows(), rows(pool("none"))),
            listOf(rows(), rows(pool("0x1")), """["1","0"]"""),
            listOf(rows(), rows(pool("0x1")), """["1","0","-1"]"""),
            listOf(rows(), rows(pool("0x1")), """{"message":"busy"}"""),
        ).forEach { replies -> assertThrows("$replies", IOException::class.java) { read(*replies.toTypedArray()) } }
    }

    private companion object {
        const val OWNER = "0x799ba07d4f98882e5885be0156e812457e76211e8cb6fd47aeb221449580cd8e"
        const val USDT = "0x357b0b74bc833e95a115ad22604854d6b0fca151cecd94111770e5d6ffc9dc2b"
    }
}
