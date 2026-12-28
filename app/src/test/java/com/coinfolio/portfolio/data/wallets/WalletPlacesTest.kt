package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.domain.ExchangeBalance
import java.math.BigDecimal
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The connected wallets in the portfolios: a wallet is counted in one at most, from the moment it is added to it, by
 * the coins its owner did not leave out; what it holds is told by the coin, not by its ticker; and the book keeps it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WalletPlacesTest {
    private class Memory(var text: String? = null) : WalletBook.Store {
        override fun read(): String? = text

        override fun write(text: String) {
            this.text = text
        }
    }

    private val store = Memory()
    private val book = WalletBook(store)

    /** The book as another start of the app reads it. */
    private fun again() = WalletBook(Memory(store.text))

    private fun connect(address: String, wallet: Wallet) =
        (book.follow(address, "", WalletChoice.New(wallet)) as WalletBook.Follow.Followed).address

    /** A Ledger with 1 ETH, 100 USDC on Ethereum and 50 on Base, and a Trezor with 0.5 BTC. */
    private fun connectBoth(): WalletsState {
        val ledger = connect(EVM, Wallet.LEDGER)
        val trezor = connect(GENESIS, Wallet.TREZOR)
        val readings = mapOf(
            ledger.id to reading(
                Network.ETHEREUM to listOf(holding(ETH, "1"), holding(USDC, "100", ON_ETHEREUM)),
                Network.BASE to listOf(holding(USDC, "50", ON_BASE)),
            ),
            trezor.id to reading(Network.BITCOIN to listOf(holding(BTC, "0.5"))),
        )
        val prices = WalletPrices(AT, mapOf("ethereum" to 3_000.0, "usd-coin" to 1.0, "bitcoin" to 90_000.0))
        return WalletsState(book.wallets, book.addresses, readings, prices)
    }

    private fun holding(coin: Coin, amount: String, contract: String? = null) =
        Holding(coin, BigDecimal(amount), contract)

    private fun reading(vararg networks: Pair<Network, List<Holding>>) =
        AddressReading(AT, networks.map { (network, held) -> NetworkReading.Read(network, held) })

    private fun WalletsState.now() = copy(wallets = book.wallets)

    @Test fun aWalletIsCountedNowhereUntilItIsAdded() {
        val state = connectBoth()
        assertNull(book.wallets[0].place)
        assertEquals(emptyList<ExchangeBalance>(), state.heldIn(null))
        assertEquals(emptyMap<String?, Double>(), state.worthByBook())

        assertTrue(book.count("1", WalletPlace(null)))
        assertTrue(book.count("2", WalletPlace("b1")))
        assertFalse("No such wallet", book.count("9", WalletPlace(null)))
        val now = state.now()
        assertEquals(listOf("1"), now.walletsIn(null).map { it.id })
        assertEquals(listOf("2"), now.walletsIn("b1").map { it.id })
        assertEquals(emptyList<ConnectedWallet>(), now.walletsIn("b2"))
        assertEquals(mapOf(null to 3_150.0, "b1" to 45_000.0), now.worthByBook())
        assertEquals(listOf(WalletPlace(null), WalletPlace("b1")), again().wallets.map { it.place })

        book.count("1", null)
        assertNull(again().wallets[0].place)
    }

    /** Each coin of each network is a balance of the wallet, with the coin it is and its last price. */
    @Test fun aCountedWalletHoldsItsCoinsAsAnExchangeDoes() {
        val state = connectBoth()
        book.count("1", WalletPlace("b1"))
        val held = state.now().heldIn("b1")
        assertEquals(
            listOf(
                ExchangeBalance("wallet/1", "ETH", 1.0, 3_000.0, coin = "ethereum"),
                ExchangeBalance("wallet/1", "USDC", 100.0, 1.0, coin = "usd-coin"),
                ExchangeBalance("wallet/1", "USDC", 50.0, 1.0, coin = "usd-coin"),
            ).map(::said),
            held.map(::said),
        )
        assertEquals("Without a price it is still held", listOf(null, null, null),
            state.now().copy(prices = null).heldIn("b1").map { it.price })
    }

    private fun said(b: ExchangeBalance) = listOf(b.exchange, b.ticker, b.quantity, b.price, b.coin, b.inRecords)

    /** The records account for 1.2 ether and 120 dollars of the wallet's, the first there is of each. */
    @Test fun whatTheRecordsAccountForIsToldApart() {
        val state = connectBoth()
        book.count("1", WalletPlace(null))
        val stored = mapOf("ethereum" to 1.2, "usd-coin" to 120.0, "bitcoin" to 3.0)
        val now = state.now()
        fun held(stored: Map<String, Double>) =
            now.heldIn(null, stored).map { "${it.ticker} ${it.quantity} ${if (it.inRecords) "recorded" else "over"}" }

        assertEquals(listOf("ETH 1.0 recorded", "USDC 100.0 recorded", "USDC 20.0 recorded", "USDC 30.0 over"),
            held(stored))
        assertEquals("Some of the first is over", listOf("ETH 0.25 recorded", "ETH 0.75 over", "USDC 100.0 over",
            "USDC 50.0 over"), held(mapOf("ethereum" to 0.25)))
        assertEquals("A hair's breadth is none", listOf("ETH 1.0 recorded", "USDC 100.0 over", "USDC 50.0 over"),
            held(mapOf("ethereum" to 0.9999999999999999)))
        assertEquals("What is not there is on its way", listOf("bitcoin 3.0", "ethereum 0.2"),
            now.away(null, stored).map { (coin, amount) -> "$coin ${Math.round(amount * 10) / 10.0}" }.sorted())
        assertEquals(30.0, now.worthOver(null, stored), 1e-9)
        assertEquals(3_150.0, now.worthOver(null, emptyMap()), 1e-9)
        assertEquals("Nothing is counted there", 0.0, now.worthOver("b1", stored), 0.0)
        assertEquals("Nor without a price", 0.0, now.copy(prices = null).worthOver(null, emptyMap()), 0.0)
    }

    /** A coin is left out by its network and contract: the same one on another network stays. */
    @Test fun aCoinLeftOutIsNotCountedWithTheWallet() {
        val state = connectBoth()
        book.count("1", WalletPlace(null))
        val coins = state.holdings("1").coins
        assertTrue(book.leave("1", coins[1].key, true))
        assertEquals(setOf("ETHEREUM:$ON_ETHEREUM"), book.wallets[0].left)
        val now = state.now()
        assertEquals(listOf(1.0, 50.0), now.heldIn(null).map { it.quantity })
        assertEquals(3_050.0, now.worthByBook()[null]!!, 0.0)
        assertEquals("The wallet itself holds all of it", coins, now.holdings("1").coins)
        assertEquals(book.wallets, again().wallets)

        book.leave("1", coins[1].key, false)
        assertEquals(emptySet<String>(), book.wallets[0].left)
        val written = JSONObject(store.text!!).getJSONArray("wallets").getJSONObject(0)
        assertFalse("Nothing is written of it", written.has("left"))
        assertFalse("No such wallet", book.leave("9", coins[1].key, true))
    }

    /** Counted without some coins, the wallet keeps those left out before. */
    @Test fun countingWithoutSomeCoinsLeavesThemOutToo() {
        connectBoth()
        book.leave("1", "BASE:$ON_BASE", true)
        book.count("1", WalletPlace(null), listOf("ETHEREUM:"))
        assertEquals(setOf("BASE:$ON_BASE", "ETHEREUM:"), again().wallets[0].left)
        book.count("1", WalletPlace("b1"))
        assertEquals("Moved, it is without the same coins", 2, again().wallets[0].left.size)
    }

    /** The portfolio a wallet is counted in is deleted: no other takes the wallet by itself. */
    @Test fun aWalletOfAPortfolioDeletedIsCountedInNone() {
        connectBoth()
        book.count("1", WalletPlace("b1"))
        book.count("2", WalletPlace(null))
        val before = store.text
        book.keepBooks(listOf("b1", "b2"))
        assertEquals("Both are there", before, store.text)
        book.keepBooks(listOf("b2"))
        assertEquals(listOf(null, WalletPlace(null)), again().wallets.map { it.place })
    }

    /** The name, the portfolio and the coins left out are each kept when another of them changes. */
    @Test fun aRenamedWalletStaysWhereItIsCounted() {
        connectBoth()
        book.count("1", WalletPlace("b1"), listOf("ETHEREUM:"))
        assertTrue(book.renameWallet("1", "Сейф"))
        val wallet = again().wallets[0]
        assertEquals(ConnectedWallet("1", Wallet.LEDGER, "Сейф", WalletPlace("b1"), setOf("ETHEREUM:")), wallet)
        assertEquals("wallet/1", wallet.holder)
    }

    @Test fun aCoinIsNamedByTheTickerAWalletShowsItBy() {
        val state = connectBoth()
        assertEquals("USDC", state.ticker("usd-coin"))
        assertNull(state.ticker("chainlink"))
    }

    private companion object {
        const val AT = 1_765_641_600_000L
        const val GENESIS = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        const val EVM = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"
        const val ON_ETHEREUM = "0xa0b86991c6218b36c1d19d4a2e9eb0ce3606eb48"
        const val ON_BASE = "0x833589fcd6edb6e08f4c7c32d4f71b54bda02913"
        val ETH = Network.ETHEREUM.coin
        val BTC = Network.BITCOIN.coin
        val USDC = Coin("USDC", "usd-coin", 6)
    }
}
