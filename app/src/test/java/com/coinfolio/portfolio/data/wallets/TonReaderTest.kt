package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.EarnKind
import java.io.IOException
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** What an address holds on TON, read from TON Center. The recorded answers are its own, fetched on 2026-12-28. */
class TonReaderTest {
    private fun read(address: String, vararg replies: String) =
        TonReader(ScriptedNode(*replies), WalletSamples.catalogue).read(address)

    private fun account(balance: String) = """{"accounts":[{"address":"$RAW","balance":$balance}]}"""

    private fun jettons(vararg held: Pair<String, String>) = held.joinToString(",", """{"jetton_wallets":[""", "]}") {
        """{"owner":"$RAW","jetton":"${it.first}","balance":"${it.second}"}"""
    }

    /** 0.0001 USDT, known by its raw address, and a jetton that is not known. */
    @Test fun readsTonAndTheKnownJettons() {
        val recorded = listOf("account", "jettons", "pools-none").map { WalletSamples.text("ton-$it.json") }
        val node = ScriptedNode(*recorded.toTypedArray())
        val reading = TonReader(node, WalletSamples.catalogue).read(OWNER)

        val expected = listOf(
            Holding(Network.TON.coin, BigDecimal("0.000000000")),
            Holding(Coin("USDT", "tether", 6), BigDecimal("0.000100"), USDT),
        )
        assertEquals(NetworkReading.Read(Network.TON, expected, unlisted = 1), reading)
        val center = "GET https://toncenter.com/api/v3"
        assertEquals(
            listOf(
                "$center/accountStates?include_boc=false&address=$RAW",
                "$center/jetton/wallets?owner_address=$RAW&exclude_zero_balance=true&limit=500&offset=0",
                "$center/staking/nominatorPools/nominator?nominator=$RAW",
            ),
            node.asked,
        )
    }

    @Test fun readsTheBalanceOfAnAddressWithoutAWallet() {
        val burn = WalletSamples.text("ton-burn-account.json")
        val reading = read("UQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAJKZ", burn, jettons(), NO_POOLS)
        assertEquals(listOf(Holding(Network.TON.coin, BigDecimal("10769.749442535"))), reading.holdings)
    }

    @Test fun anAddressNeverUsedHoldsNothing() {
        val reading = read(OWNER, """{"accounts":[],"address_book":{}}""", jettons(), NO_POOLS)
        val nothing = Holding(Network.TON.coin, BigDecimal("0.000000000"))
        assertEquals(NetworkReading.Read(Network.TON, listOf(nothing)), reading)
    }

    /** A page as long as it can be is not the last: the next one is asked for, and a jetton told twice is one. */
    @Test fun readsEveryPageOfJettons() {
        val first = jettons(*Array(500) { "0:%064X".format(it) to "1" })
        val second = jettons("0:%064X".format(7) to "2", USDT_RAW to "3000000")
        val node = ScriptedNode(account("\"5\""), first, second, NO_POOLS)
        val reading = TonReader(node, WalletSamples.catalogue).read(OWNER)

        assertEquals(500, reading.unlisted)
        assertEquals(BigDecimal("3.000000"), reading.holdings.last().amount)
        assertEquals("500", node.asked[2].substringAfter("&offset="))
    }

    /** Coins in a nominator pool are no part of the account's balance: they are added to it. */
    @Test fun addsWhatIsInNominatorPools() {
        val pool = "Uf-GI1dwfbyRN2bNsQt7EcYmorZRDAvErPiWllQpfO2ozNw_"
        val reading = read(OWNER, account("\"5\""), jettons(), WalletSamples.text("ton-pools.json"))
        val amount = BigDecimal("2821738.278186939")
        val staked = StakedPart(amount, EarnKind.STAKING, reading.stakes?.parts?.single()?.place)
        assertEquals(StakeReading(listOf(staked), over = true), reading.stakes)
        assertEquals(pool, staked.place)
        assertEquals(BigDecimal("0.000000005"), reading.holdings.single().amount)
        assertEquals(BigDecimal("2821738.278186944"), reading.held.single().amount)

        val waiting = WalletSamples.text("ton-pools.json")
            .replace(""""pending_balance":"0"""", """"pending_balance":"7"""")
        val parts = read(OWNER, account("\"5\""), jettons(), waiting).stakes?.parts
        assertEquals(StakedPart(BigDecimal("0.000000007"), EarnKind.STARTING, pool), parts?.last())
    }

    /** The balance is told even so, with why the pools are not known. */
    @Test fun poolsThatAreNotToldAreLeftUnknown() {
        val answers = listOf(
            """{"error":"busy"}""",
            """{"nominator_pools":[{"pool_address":"0:1","balance":"1","pending_balance":"0"}]}""",
            WalletSamples.text("ton-pools.json").replace("2821738278186939", "-1"),
        )
        for (answer in answers) {
            val reading = read(OWNER, account("\"5\""), jettons(), answer)
            assertEquals(BigDecimal("0.000000005"), reading.held.single().amount)
            assertEquals(emptyList<StakedPart>(), reading.stakes?.parts)
            assertTrue(answer, reading.stakes?.failure.orEmpty().startsWith("TON Center answered the stakes"))
        }
    }

    @Test fun anAnswerThatMakesNoSenseIsAnError() {
        val other = "0:%064X".format(1)
        listOf(
            listOf(account("\"5\"").replace(RAW, other), jettons()),
            listOf(account("5"), jettons()),
            listOf(account("\"-5\""), jettons()),
            listOf("""{"error":"Ratelimit exceed"}""", jettons()),
            listOf(account("\"5\""), jettons(USDT_RAW to "1").replace(RAW, other)),
            listOf(account("\"5\""), jettons(USDT_RAW to "1.5")),
            listOf(account("\"5\""), """{"ok":true}"""),
        ).forEach { replies ->
            assertThrows("$replies", IOException::class.java) { read(OWNER, *replies.toTypedArray()) }
        }
    }

    private companion object {
        const val NO_POOLS = """{"nominator_pools":[]}"""
        const val OWNER = "UQABSTaF0A-Vq-fLE2wooBSuru2SvyE9GDq-7o3Fgi1six6U"
        const val RAW = "0:01493685D00F95ABE7CB136C28A014AEAEED92BF213D183ABEEE8DC5822D6C8B"
        const val USDT = "EQCxE6mUtQJKFnGfaROTKOt1lZbDiiX1kCixRv7Nw2Id_sDs"
        const val USDT_RAW = "0:B113A994B5024A16719F69139328EB759596C38A25F59028B146FECDC3621DFE"
    }
}
