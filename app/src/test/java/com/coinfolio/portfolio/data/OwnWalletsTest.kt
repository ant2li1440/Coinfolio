package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.imports.Leg
import com.coinfolio.portfolio.data.wallets.AddressReading
import com.coinfolio.portfolio.data.wallets.Coin
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Holding
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.NetworkReading
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.coinfolio.portfolio.data.wallets.WalletChoice
import com.coinfolio.portfolio.data.wallets.WalletHistories
import com.coinfolio.portfolio.data.wallets.WalletPlace
import com.coinfolio.portfolio.data.wallets.count
import com.coinfolio.portfolio.data.wallets.leave
import com.coinfolio.portfolio.data.wallets.ownIn
import java.math.BigDecimal
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The connected wallets as the records of a portfolio's exchanges need them, and what comes of the two together: one
 * bitcoin bought on Binance and sent to a Ledger of the same portfolio is still held, for what was paid.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OwnWalletsTest : ExchangeBooksHeldStories() {
    @get:Rule val folder = TemporaryFolder()

    private class Memory(var text: String? = null) : WalletBook.Store {
        override fun read() = text

        override fun write(text: String) {
            this.text = text
        }
    }

    private val wallets by lazy { WalletBook(Memory(), WalletHistories(folder.root)) }
    private val binance = Exchanges.BINANCE
    private val main = WalletPlace(null)

    private fun follow(address: String, choice: WalletChoice = WalletChoice.New(Wallet.LEDGER)): FollowedAddress =
        (wallets.follow(address, "", choice) as WalletBook.Follow.Followed).address

    private fun read(address: FollowedAddress, day: String, vararg networks: NetworkReading) =
        wallets.keep(address, AddressReading(at(day), networks.toList()))

    private fun bitcoin(amount: String, used: List<String> = emptyList()) =
        NetworkReading.Read(Network.BITCOIN, listOf(Holding(Network.BITCOIN.coin, BigDecimal(amount))), used = used)

    private fun sent(quantity: Double, to: String) =
        ExchangeTransfer("w1", at("2024-02-01"), false, "BTC", quantity, TransferMark.of(to, null))

    /** The marks of each address told of, as the addresses of [known] they are. */
    private fun told(book: String?, vararg known: String) = wallets.ownIn(book).map { own ->
        known.filter { TransferMark.of(it, null).address in own.marks }.also { assertEquals(own.marks.size, it.size) }
    }

    @Test fun onlyWalletsCountedInThePortfolioAreItsOwn() {
        val first = follow(FIRST)
        val second = follow(SECOND)
        for (address in listOf(first, second)) read(address, "2024-03-01", bitcoin("1"))
        assertEquals("Counted in none", emptyList<Any>(), wallets.ownIn(null))

        wallets.count(first.owner, main)
        wallets.count(second.owner, WalletPlace("b1"))
        assertEquals(listOf(listOf(FIRST)), told(null, FIRST, SECOND))
        assertEquals(listOf(listOf(SECOND)), told("b1", FIRST, SECOND))
        assertEquals(1, wallets.ownIn(null).single().seen.sightings.size)
    }

    @Test fun anAddressNeverReadWholeSaysNothingYet() {
        val address = follow(FIRST)
        wallets.count(address.owner, main)
        assertEquals(0, wallets.ownIn(null).size)

        read(address, "2024-03-01", NetworkReading.Failed(Network.BITCOIN, "no answer"))
        assertEquals(0, wallets.ownIn(null).size)
        read(address, "2024-03-02", bitcoin("0"))
        assertEquals(1, wallets.ownIn(null).size)
        assertEquals("Nor does a book that keeps no histories", 0, WalletBook(Memory()).ownIn(null).size)
    }

    @Test fun anAccountIsAllItsAddresses() {
        val alone = follow(FIRST)
        val account = follow(ACCOUNT, WalletChoice.Connected(alone.owner))
        wallets.count(alone.owner, main)
        read(alone, "2024-03-01", bitcoin("1"))
        read(account, "2024-03-01", bitcoin("3", used = listOf(SECOND)))
        assertEquals(listOf(listOf(FIRST), listOf(SECOND, ACCOUNT)), told(null, FIRST, SECOND, ACCOUNT))

        read(account, "2024-03-02", bitcoin("4", used = listOf(SECOND, FIRST)))
        assertEquals("The address followed before is one of the account's: it is told of once",
            listOf(listOf(FIRST, SECOND, ACCOUNT)), told(null, FIRST, SECOND, ACCOUNT))
    }

    @Test fun aCoinLeftOutOfTheWalletIsNoPartOfThePortfolio() {
        val usdc = Holding(Coin("USDC", "usd-coin", 6), BigDecimal.TEN, "0xa0b8")
        val ether = Holding(Network.ETHEREUM.coin, BigDecimal.ONE)
        val address = follow(EVM)
        wallets.count(address.owner, main)
        read(address, "2024-03-01", NetworkReading.Read(Network.ETHEREUM, listOf(ether, usdc)),
            NetworkReading.Read(Network.BASE, listOf(ether)))
        assertEquals(emptySet<String>(), wallets.ownIn(null).single().left)

        wallets.leave(address.owner, "ETHEREUM:0xa0b8", true)
        assertEquals(setOf("usd-coin"), wallets.ownIn(null).single().left)
        wallets.leave(address.owner, "BASE:", true)
        assertEquals("On one network, so on all", setOf("usd-coin", "ethereum"), wallets.ownIn(null).single().left)
    }

    /** One bitcoin bought on Binance and withdrawn to [FIRST]; the Ledger is read on 1 March and holds [held]. */
    private fun boughtAndSent(held: String): FollowedAddress {
        val ledger = follow(FIRST)
        connect(binance)
        now = at("2024-03-01")
        reads(binance, buy("BTC-USDT", at("2024-01-10"), 1.0, 40_000.0))
        moves(binance, sent(1.0, FIRST))
        sees(binance, at("2024-03-01"), "USDT 5 at 1")
        read(ledger, "2024-03-01", bitcoin(held))
        return ledger
    }

    private fun held(book: String? = null) =
        ExchangeBooks.held(context, book, emptyList(), ZoneOffset.UTC, wallets.ownIn(book)).records

    private fun ofBitcoin(records: HeldRecords) = records.purchases.filter { it.coin == "bitcoin" }
        .map { "bought ${it.quantity} for ${it.invested}" } +
        records.operations.filter { it.coin == "bitcoin" }.map { "sold ${it.soldQuantity()}" }

    @Test fun coinsSentToTheWalletStayInThePortfolioForWhatWasPaid() {
        val ledger = boughtAndSent("1.5")
        assertEquals("The wallet is counted in no portfolio: the coins left it", listOf("bought 1.0 for 40000.0"),
            ofBitcoin(held()).take(1))
        assertEquals(emptyMap<String, Double>(), held().stored)

        wallets.count(ledger.owner, main)
        val records = held()
        assertEquals(listOf("bought 1.0 for 40000.0"), ofBitcoin(records))
        assertEquals(mapOf("bitcoin" to 1.0), records.stored)
        assertEquals("Nothing is estimated", emptySet<String>(),
            records.estimated.intersect(records.purchases.filter { it.coin == "bitcoin" }.map { it.id }.toSet()))

        wallets.count(ledger.owner, WalletPlace("b1"))
        assertEquals("In another portfolio they are gone from this one", emptyMap<String, Double>(), held().stored)
        assertEquals("And no exchange of that one says what was paid", emptyList<String>(), ofBitcoin(held("b1")))
    }

    @Test fun whatIsInTheWalletsIsAPartOfWhatIsTold() {
        val records = HeldRecords(stored = mapOf("bitcoin" to 1.0))
        assertTrue(records.same(HeldRecords(stored = mapOf("bitcoin" to 1.0))))
        assertFalse(records.same(HeldRecords.NONE))
        assertFalse(records.same(HeldRecords(stored = mapOf("bitcoin" to 0.5))))
    }

    /** The records are worked out again by themselves when a wallet is read, added, or changed. */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aChangeOfTheWalletsIsAChangeOfTheRecords() = runTest {
        val ledger = boughtAndSent("1")
        val told = ArrayList<Map<String, Double>>()
        val repository = HeldRecordsRepository(context, Source(mapOf(BTC_THEN to 50_000.0)),
            StandardTestDispatcher(testScheduler), wallets = wallets::ownIn)
        val open = HeldRecordsRepository.Open(null, emptyList())
        backgroundScope.launch { repository.held { open }.collect { told += it.stored } }
        runCurrent()
        assertEquals(emptyMap<String, Double>(), told.last())

        wallets.count(ledger.owner, main)
        runCurrent()
        assertEquals(mapOf("bitcoin" to 1.0), told.last())

        now = at("2024-04-01")
        read(ledger, "2024-04-01", bitcoin("0.25"))
        runCurrent()
        assertEquals("Three quarters are spent", mapOf("bitcoin" to 0.25), told.last())

        val before = told.size
        read(ledger, "2024-04-01", bitcoin("0.25"))
        wallets.edit(ledger.owner) { it }
        runCurrent()
        assertEquals("Nothing new: nothing to work out", before, told.size)

        wallets.leave(ledger.owner, "BITCOIN:", true)
        runCurrent()
        assertEquals("Left out of the portfolio", emptyMap<String, Double>(), told.last())
        wallets.leave(ledger.owner, "BITCOIN:", false)
        wallets.forget(ledger.id)
        runCurrent()
        assertEquals("Followed no more", emptyMap<String, Double>(), told.last())
    }

    private companion object {
        const val FIRST = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
        const val SECOND = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        const val EVM = "0x742d35Cc6634C0532925a3b844Bc454e4438f44e"
        const val ACCOUNT = "xpub6CUGRUonZSQ4TWtTMmzXdrXDtypWKiKrhko4egpiMZbpiaQL2jkwSB1icq" +
            "Yh2cfDfVxdx4df189oLKnC5fSwqPfgyP3hooxujYzAu3fDVmz"
        val BTC_THEN = Leg.Coin("bitcoin", "BTC") to "2024-04-01"
    }
}
