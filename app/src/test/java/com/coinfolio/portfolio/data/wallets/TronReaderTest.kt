package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.EarnKind
import java.io.IOException
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * What an address holds on Tron, read from TronGrid. The recorded answer is TronGrid's own, fetched on 2026-12-28,
 * about an address that staked its TRX and lent most of it, and that was sent eight tokens.
 */
class TronReaderTest {
    private class Node(private val reply: String) : WalletTransport {
        val asked = mutableListOf<String>()

        override fun get(url: String): String = reply.also { asked += url }

        override fun post(url: String, json: String): String = error("Tron is read with GET, not $url")
    }

    private fun read(reply: String) = TronReader(Node(reply), WalletSamples.catalogue).read(STAKER)

    /** An answer about [STAKER] whose account has [fields] too. */
    private fun account(fields: String) = """{"data":[{"address":"$STAKER_HEX",$fields}],"success":true}"""

    private fun trx(fields: String) = read(account(fields)).holdings.single().amount.toPlainString()

    /** 11.064783 TRX free, 173 staked, 1 077 454 lent as bandwidth and 21 645 as energy; one token of eight known. */
    @Test fun readsTrxWithTheStakedAndTheKnownTokens() {
        val node = Node(WalletSamples.text("trongrid-staked.json"))
        val reading = TronReader(node, WalletSamples.catalogue).read(STAKER)

        val nft = "TFczxzPhnThNSqr5by8tvxsdCFRRz6cPNq"
        val expected = listOf(
            Holding(Network.TRON.coin, BigDecimal("1099283.064783")),
            Holding(Coin("NFT", "apenft", 6), BigDecimal("116695990.622909"), nft),
        )
        val staked = StakeReading(listOf(StakedPart(BigDecimal("1099272.000000"), EarnKind.STAKING)), over = false)
        assertEquals(NetworkReading.Read(Network.TRON, expected, unlisted = 7, stakes = staked), reading)
        assertEquals(expected, reading.held)
        assertEquals(listOf("https://api.trongrid.io/v1/accounts/$STAKER"), node.asked)
    }

    /** Every place an account's own TRX is written in; what others lent it is not its own. */
    @Test fun countsEachStakedPartOnce() {
        assertEquals("0.000001", trx(""""balance":1"""))
        assertEquals("0.000000", trx(""""create_time":1"""))
        assertEquals("0.000005", trx(""""frozenV2":[{"amount":2},{"type":"ENERGY","amount":3},{"type":"POWER"}]"""))
        assertEquals("0.000009", trx(""""unfrozenV2":[{"type":"ENERGY","unfreeze_amount":9}]"""))
        assertEquals("0.000004", trx(""""frozen":[{"expire_time":7,"frozen_balance":4}]"""))
        assertEquals(
            "0.000003",
            trx(""""delegated_frozenV2_balance_for_bandwidth":1,"delegated_frozen_balance_for_bandwidth":2"""),
        )
        val energy = """"delegated_frozenV2_balance_for_energy":10,"delegated_frozen_balance_for_energy":20"""
        assertEquals(
            "0.000330",
            trx(""""account_resource":{$energy,"frozen_balance_for_energy":{"expire_time":7,"frozen_balance":300}}"""),
        )
        val lent = """"acquired_delegated_frozenV2_balance_for"""
        assertEquals("0.000000", trx("""${lent}_bandwidth":5,"account_resource":{${lent}_energy":5}"""))
    }

    /** What is taken out of staking comes back on a day of its own, 14 days after it was asked for. */
    @Test fun tellsWhenTrxComesBack() {
        val back = """{"type":"ENERGY","unfreeze_amount":7,"unfreeze_expire_time":1799684325000}"""
        val same = """{"unfreeze_amount":2,"unfreeze_expire_time":1799684325000}"""
        val later = """{"unfreeze_amount":1,"unfreeze_expire_time":1799684325001}"""
        val reading = read(account(""""balance":5,"frozenV2":[{"amount":3}],"unfrozenV2":[$back,$same,$later]"""))

        val parts = listOf(
            StakedPart(BigDecimal("0.000003"), EarnKind.STAKING),
            StakedPart(BigDecimal("0.000009"), EarnKind.ENDING, until = 1_799_684_325_000),
            StakedPart(BigDecimal("0.000001"), EarnKind.ENDING, until = 1_799_684_325_001),
        )
        assertEquals(StakeReading(parts, over = false), reading.stakes)
        assertEquals(BigDecimal("0.000018"), reading.held.single().amount)
    }

    @Test fun anAddressNeverUsedHoldsNothing() {
        val nothing = Holding(Network.TRON.coin, BigDecimal("0.000000"))
        assertEquals(
            NetworkReading.Read(Network.TRON, listOf(nothing)),
            read("""{"data":[],"success":true,"meta":{"at":1,"page_size":0}}"""),
        )
    }

    @Test fun aTokenHeldNoMoreIsNotCounted() {
        val reading = read(account(""""trc20":[{"TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t":"0"},{"TX":"0"},{"TY":"1"}]"""))
        assertEquals(listOf("TRX"), reading.holdings.map { it.coin.ticker })
        assertEquals(1, reading.unlisted)
    }

    @Test fun anAnswerThatMakesNoSenseIsAnError() {
        listOf(
            """{"data":[{"address":"410000000000000000000000000000000000000000","balance":5}],"success":true}""",
            """{"data":[],"success":false}""",
            """{"data":[],"error":"no"}""",
            """{"data":[{"address":"$STAKER_HEX"},{"address":"$STAKER_HEX"}],"success":true}""",
            account(""""balance":-5"""),
            account(""""balance":1.5"""),
            account(""""frozenV2":[{"amount":"5"}]"""),
            account(""""trc20":[{"TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t":"-5"}]"""),
            account(""""trc20":["TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t"]"""),
            "",
        ).forEach { reply -> assertThrows(reply, IOException::class.java) { read(reply) } }
    }

    private companion object {
        const val STAKER = "TWPYG19tPB7zpEfkYv7dqKhF2CKhHfDwsN"
        const val STAKER_HEX = "41dffc9301ca831eabe8aafa1cdfc5803dd8deb5f9"
    }
}
