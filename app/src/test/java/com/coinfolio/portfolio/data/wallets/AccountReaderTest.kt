package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import java.io.InterruptedIOException
import java.math.BigDecimal
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a whole account holds, its addresses worked out of its key and read one after another. The recorded answers are
 * mempool.space's and litecoinspace.org's own, fetched on 2026-12-28, for the accounts of the wallet with the recovery
 * words «all all all…» that Trezor tests with.
 */
class AccountReaderTest {
    /** An explorer that knows what each address of [paid] received and spent; any other was never paid to. */
    private class Explorer(
        private val paid: Map<String, Pair<Long, Long>> = emptyMap(),
        private val recorded: JSONObject? = null,
        private val failing: (String) -> Boolean = { false },
    ) : WalletTransport {
        val asked = mutableListOf<String>()

        override fun get(url: String): String {
            asked += url
            if (failing(url)) throw IOException("HTTP 429 from $url")
            val address = url.substringAfterLast('/')
            if (recorded != null) return recorded.getJSONObject(address).toString()
            val (received, spent) = paid[address] ?: (0L to 0L)
            val stats = """{"funded_txo_sum":$received,"spent_txo_sum":$spent}"""
            val none = """{"funded_txo_sum":0,"spent_txo_sum":0}"""
            return """{"address":"$address","chain_stats":$stats,"mempool_stats":$none}"""
        }

        override fun post(url: String, json: String): String = throw AssertionError("Nothing is posted")

        fun addresses() = asked.map { it.substringAfterLast('/') }
    }

    private fun recorded(name: String) = Explorer(recorded = JSONObject(WalletSamples.text(name)))

    private val key = requireNotNull(AccountKey.parse(XPUB))

    private fun at(script: Script, change: Boolean, index: Int, of: AccountKey = key) =
        of.address(script, of.branch(change).child(index))

    private fun read(explorer: Explorer, text: String = XPUB, network: Network = Network.BITCOIN) =
        AccountReader(BitcoinReader(explorer)).read(network, requireNotNull(AccountKey.parse(text)))

    private fun held(reading: NetworkReading.Read) = reading.holdings.single().amount.toPlainString()

    /** Everything it received it spent; twenty unused addresses end each branch. */
    @Test fun anAccountIsReadToItsLastAddress() {
        val explorer = recorded("account-btc-segwit.json")
        val reading = read(explorer, SEGWIT)
        assertEquals(listOf(Holding(Network.BITCOIN.coin, BigDecimal("0.00000000"))), reading.holdings)
        assertEquals(17, reading.used.size)
        assertEquals(57, explorer.asked.size)
        assertEquals("https://mempool.space/api/address/bc1qannfxke2tfd4l7vhepehpvt05y83v3qsf6nfkk", explorer.asked[0])
        assertTrue("The key itself is not sent", explorer.asked.none { "pub" in it.substringAfterLast('/') })
    }

    @Test fun aLitecoinAccountIsReadFromLitecoinsExplorer() {
        val explorer = recorded("account-ltc-legacy.json")
        val reading = read(explorer, "pkh($LITECOIN)", Network.LITECOIN)
        assertEquals(Network.LITECOIN.coin to "0.00000000", reading.holdings.single().coin to held(reading))
        assertEquals(7, reading.used.size)
        assertEquals(47, explorer.asked.size)
        assertTrue(explorer.asked.all { it.startsWith("https://litecoinspace.org/api/address/L") })
    }

    /** What was paid to it, what is left of the change, and the address after nineteen unused ones. */
    @Test fun theCoinsOfAllItsAddressesAreAdded() {
        val paid = mapOf(
            at(Script.SEGWIT, false, 0) to (100_000L to 100_000L),
            at(Script.SEGWIT, false, 3) to (250L to 0L),
            at(Script.SEGWIT, false, 23) to (5_000_000_000L to 0L),
            at(Script.SEGWIT, true, 0) to (90_000L to 1L),
        )
        val explorer = Explorer(paid)
        val reading = read(explorer, SEGWIT_OF_XPUB)
        assertEquals("50.00090249", held(reading))
        assertEquals(paid.keys.toList(), reading.used)
        assertEquals(44 + 21, explorer.asked.size)
    }

    /** After twenty in a row wallets themselves look no further. */
    @Test fun twentyUnusedAddressesEndABranch() {
        val far = mapOf(at(Script.SEGWIT, false, 0) to (5L to 0L), at(Script.SEGWIT, false, 21) to (7L to 0L))
        assertEquals("0.00000005", held(read(Explorer(far), SEGWIT_OF_XPUB)))
    }

    /** «xpub» does not tell how its addresses are written: the ones paid to are found, the change only of those. */
    @Test fun theWayTheAddressesAreWrittenIsFound() {
        for (script in Script.entries) {
            val explorer = Explorer(mapOf(at(script, false, 0) to (700L to 0L), at(script, true, 2) to (30L to 0L)))
            val reading = read(explorer)
            assertEquals("$script", "0.00000730", held(reading))
            assertEquals("$script", listOf(at(script, false, 0), at(script, true, 2)), reading.used)
            assertEquals("Four to tell, then two branches", 4 + 21 + 23, explorer.asked.size)
        }
    }

    /** Its first address was skipped: each way is looked through to the twentieth. */
    @Test fun anAccountWithoutItsFirstAddressIsFoundToo() {
        val explorer = Explorer(mapOf(at(Script.LEGACY, false, 5) to (11L to 0L)))
        assertEquals("0.00000011", held(read(explorer)))
        assertEquals(4 + 20 + 20 + 26 + 20, explorer.asked.size)
    }

    @Test fun anAccountNeverUsedHoldsNothing() {
        val explorer = Explorer()
        val reading = read(explorer)
        assertEquals("0.00000000" to emptyList<String>(), held(reading) to reading.used)
        assertEquals(4 + 4 * 20, explorer.asked.size)
    }

    /** The second explorer answers where the first refuses; when neither does, nothing is said of the account. */
    @Test fun anotherExplorerIsAskedWhenOneRefuses() {
        val first = at(Script.SEGWIT, false, 0)
        val busy = Explorer(mapOf(first to (9L to 0L)), failing = { "mempool" in it && first !in it })
        assertEquals("0.00000009", held(read(busy, SEGWIT_OF_XPUB)))
        assertTrue(busy.asked.contains("https://blockstream.info/api/address/${at(Script.SEGWIT, true, 0)}"))

        val refused = at(Script.SEGWIT, true, 1)
        val down = Explorer(mapOf(first to (9L to 0L)), failing = { refused in it })
        val failure = assertThrows(IOException::class.java) { read(down, SEGWIT_OF_XPUB) }
        assertEquals("HTTP 429 from https://mempool.space/api/address/$refused", failure.message)
    }

    /** A sum of a part of the addresses is never told as the account's. */
    @Test fun anAccountWithoutEndIsAnError() {
        val endless = object : WalletTransport {
            override fun get(url: String): String {
                val one = """{"funded_txo_sum":1,"spent_txo_sum":0}"""
                return """{"address":"${url.substringAfterLast('/')}","chain_stats":$one,"mempool_stats":$one}"""
            }

            override fun post(url: String, json: String): String = throw AssertionError("Nothing is posted")
        }
        val reader = AccountReader(BitcoinReader(endless))
        val failure = assertThrows(IOException::class.java) { reader.read(Network.BITCOIN, key) }
        assertEquals("The account has more than ${AccountReader.MOST} addresses", failure.message)
    }

    /** Signing out, or closing the app's work, stops a long reading between two addresses. */
    @Test fun aCancelledReadingAsksNoMore() {
        val explorer = Explorer(failing = { url ->
            if (at(Script.SEGWIT, false, 2) in url) Thread.currentThread().interrupt()
            false
        })
        assertThrows(InterruptedIOException::class.java) { read(explorer, SEGWIT_OF_XPUB) }
        assertTrue("The mark is taken off for the tests after", Thread.interrupted())
        assertEquals(List(3) { at(Script.SEGWIT, false, it) }, explorer.addresses())
    }

    private companion object {
        const val XPUB = "xpub6BiVtCpG9fQPxnPmHXG8PhtzQdWC2Su4qWu6XW9tpWFYhxydCLJGrWBJZ5H6qTAHdPQ7pQhtpjiYZVZARo" +
            "14qHiay2fvrX996oEP42u8wZy"
        const val SEGWIT_OF_XPUB = "wpkh($XPUB)"
        const val SEGWIT = "zpub6rszzdAK6RuafeRwyN8z1cgWcXCuKbLmjjfnrW4fWKtcoXQ8787214pNJjnBG5UATyghuNzjn6Lfp5k5xy" +
            "mrLFJnCy46bMYJPyZsbpFGagT"
        const val LITECOIN = "Ltub2Y8PyEMWQVgiX4L4gVzU8PakBTQ2WBxFdS6tJARQeasUUfXmBut2jGShnQyD3jgyBf7mmvs5jPNgmgXad5" +
            "J6M8a8FiZK78dbT21fYtTAC9a"
    }
}
