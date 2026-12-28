package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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
        val node = ScriptedNode(WalletSamples.text("ton-account.json"), WalletSamples.text("ton-jettons.json"))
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
            ),
            node.asked,
        )
    }

    @Test fun readsTheBalanceOfAnAddressWithoutAWallet() {
        val burn = WalletSamples.text("ton-burn-account.json")
        val reading = read("UQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAJKZ", burn, jettons())
        assertEquals(listOf(Holding(Network.TON.coin, BigDecimal("10769.749442535"))), reading.holdings)
    }

    @Test fun anAddressNeverUsedHoldsNothing() {
        val reading = read(OWNER, """{"accounts":[],"address_book":{}}""", jettons())
        val nothing = Holding(Network.TON.coin, BigDecimal("0.000000000"))
        assertEquals(NetworkReading.Read(Network.TON, listOf(nothing)), reading)
    }

    /** A page as long as it can be is not the last: the next one is asked for, and a jetton told twice is one. */
    @Test fun readsEveryPageOfJettons() {
        val first = jettons(*Array(500) { "0:%064X".format(it) to "1" })
        val node = ScriptedNode(account("\"5\""), first, jettons("0:%064X".format(7) to "2", USDT_RAW to "3000000"))
        val reading = TonReader(node, WalletSamples.catalogue).read(OWNER)

        assertEquals(500, reading.unlisted)
        assertEquals(BigDecimal("3.000000"), reading.holdings.last().amount)
        assertEquals("500", node.asked.last().substringAfter("&offset="))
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
        const val OWNER = "UQABSTaF0A-Vq-fLE2wooBSuru2SvyE9GDq-7o3Fgi1six6U"
        const val RAW = "0:01493685D00F95ABE7CB136C28A014AEAEED92BF213D183ABEEE8DC5822D6C8B"
        const val USDT = "EQCxE6mUtQJKFnGfaROTKOt1lZbDiiX1kCixRv7Nw2Id_sDs"
        const val USDT_RAW = "0:B113A994B5024A16719F69139328EB759596C38A25F59028B146FECDC3621DFE"
    }
}
