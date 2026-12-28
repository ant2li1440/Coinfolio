package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.PriceChain
import java.math.BigDecimal
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The followed addresses' refresh, with nodes and prices replaced by fakes: every address read, then the prices of
 * the coins held; what an account signed out of brings back is dropped.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WalletRepositoryTest {
    /** A store kept in memory. */
    private class Memory(var text: String? = null) : WalletBook.Store {
        override fun read(): String? = text

        override fun write(text: String) {
            this.text = text
        }
    }

    private val book = Memory()
    private val priceStore = Memory()
    private val read = mutableListOf<String>()
    private val asked = mutableListOf<Set<String>>()

    /** What each address shows, by address; [during] runs as an address is read. */
    private var shows: (FollowedAddress) -> AddressReading = { reading(it) }
    private var during: (FollowedAddress) -> Unit = {}
    private var answer: (Set<String>) -> PriceChain.Answer = { ids -> priced(PRICES.filterKeys { it in ids }) }

    private fun TestScope.repository() = WalletRepository(
        WalletBook(book),
        priceStore,
        { address ->
            read += address.address
            during(address)
            shows(address)
        },
        { ids ->
            asked += ids
            answer(ids)
        },
        clock = { AT },
        io = StandardTestDispatcher(testScheduler),
    )

    private fun priced(prices: Map<String, Double>) =
        PriceChain.Answer(CoinGeckoClient.MarketSnapshot(prices + ("dogecoin" to 0.1), emptyMap()), null)

    private fun reading(address: FollowedAddress): AddressReading = when (address.kind) {
        AddressKind.BITCOIN -> AddressReading(AT, listOf(read(Network.BITCOIN, Network.BITCOIN.coin to "0.5")))
        AddressKind.EVM -> AddressReading(
            AT,
            listOf(
                read(Network.ETHEREUM, Network.ETHEREUM.coin to "1.25", USDC to "0.000000"),
                NetworkReading.Failed(Network.BASE, "Timed out"),
            ),
        )
        AddressKind.SOLANA -> AddressReading(AT, listOf(read(Network.SOLANA, Network.SOLANA.coin to "0")))
        else -> error("No address of ${address.kind} here")
    }

    private fun read(network: Network, vararg holdings: Pair<Coin, String>) = NetworkReading.Read(
        network,
        holdings.map { (coin, amount) -> Holding(coin, BigDecimal(amount), Tokens.contract(network, coin.ticker)) },
    )

    @Test fun aRefreshReadsEveryAddressInTurnThenPricesTheCoinsHeld() = runTest {
        val repository = repository()
        val bitcoin = (repository.add(GENESIS, "Cold") as WalletBook.Follow.Followed).address
        val evm = (repository.add(EVM, "") as WalletBook.Follow.Followed).address

        repository.refresh()

        assertEquals(listOf(GENESIS, EVM), read)
        assertEquals(listOf(setOf("bitcoin", "ethereum")), asked)
        val expected = WalletPrices(AT, mapOf("bitcoin" to BTC_USD, "ethereum" to ETH_USD))
        val wallets = listOf(ConnectedWallet("1", Wallet.OTHER), ConnectedWallet("2", Wallet.OTHER))
        val readings = mapOf("1" to reading(bitcoin), "2" to reading(evm))
        assertEquals(WalletsState(wallets, listOf(bitcoin, evm), readings, expected), repository.state.value)
        assertEquals(expected, WalletPrices.decode(priceStore.text))
        assertEquals(reading(evm), WalletBook(book).reading("2"))
    }

    /** The next refresh finds the node down: the coins known before stay, priced as before. */
    @Test fun aNetworkThatFailsAtTheNextRefreshKeepsItsCoinsAndTheirPrices() = runTest {
        val repository = repository()
        repository.add(GENESIS, "")
        repository.refresh()
        shows = { AddressReading(AT + 1, listOf(NetworkReading.Failed(Network.BITCOIN, "HTTP 503"))) }

        repository.refresh()

        val state = repository.state.value
        val held = listOf(Holding(Network.BITCOIN.coin, BigDecimal("0.5")))
        assertEquals(
            AddressReading(AT + 1, listOf(NetworkReading.Failed(Network.BITCOIN, "HTTP 503", LastRead(AT, held)))),
            state.readings["1"],
        )
        assertEquals(listOf(setOf("bitcoin"), setOf("bitcoin")), asked)
        assertEquals(0.5 * BTC_USD, state.prices?.worth(state.readings.getValue("1"))?.usd)
    }

    /**
     * The bitcoin address is not answered until the Ethereum-like one is asked about; two of one kind, which the same
     * node is asked about, never are at once.
     */
    @Test fun kindsAreReadAtOnceAndTheAddressesOfAKindInTurn() {
        val met = CountDownLatch(2)
        val now = AtomicInteger()
        val most = AtomicInteger()
        val repository = WalletRepository(
            WalletBook(book),
            priceStore,
            { address ->
                if (address.kind == AddressKind.EVM) most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
                met.countDown()
                check(met.await(WAIT_SECONDS, TimeUnit.SECONDS)) { "The other kind is not read" }
                if (address.kind == AddressKind.EVM) now.decrementAndGet()
                reading(address)
            },
            { ids -> answer(ids) },
            clock = { AT },
        )
        for (address in listOf(EVM, GENESIS, OTHER_EVM)) repository.add(address, "")

        runBlocking { repository.refresh() }

        assertEquals(3, repository.state.value.readings.size)
        assertEquals("Two of a kind at once", 1, most.get())
    }

    @Test fun whatIsShownChangesAsTheRefreshGoes() = runTest {
        val repository = repository()
        repository.add(GENESIS, "")
        repository.add(EVM, "")
        val seen = mutableListOf<Pair<Boolean, Int>>()
        during = { repository.state.value.let { seen += it.refreshing to it.readings.size } }

        repository.refresh()

        assertEquals(listOf(true to 0, true to 1), seen)
        assertFalse(repository.state.value.refreshing)
    }

    /** No coin is held, or no address followed: nothing to price, and no provider is asked. */
    @Test fun nothingHeldAsksNoPrices() = runTest {
        val repository = repository()
        repository.refresh()
        repository.add(SOLANA, "")
        repository.refresh()

        assertEquals(listOf(SOLANA), read)
        assertEquals(emptyList<Set<String>>(), asked)
        assertNull(repository.state.value.prices)
    }

    /**
     * No provider answers: the earlier prices stay, and the main source's reason is shown until the next refresh, even
     * one with nothing to price.
     */
    @Test fun pricesThatCannotBeFetchedLeaveTheEarlierOnes() = runTest {
        val repository = repository()
        repository.add(GENESIS, "")
        repository.refresh()
        val earlier = repository.state.value.prices
        answer = { PriceChain.Answer(null, "HTTP 429 from CoinGecko") }

        repository.refresh()

        assertEquals(WalletPrices(AT, mapOf("bitcoin" to BTC_USD)), earlier)
        assertEquals(earlier, repository.state.value.prices)
        assertEquals("HTTP 429 from CoinGecko", repository.state.value.priceFailure)
        assertEquals(earlier, WalletPrices.decode(priceStore.text))
        repository.forget("1")
        repository.refresh()
        assertNull(repository.state.value.priceFailure)
    }

    @Test fun pricesAreKeptOnThePhone() = runTest {
        repository().apply {
            add(GENESIS, "")
            refresh()
        }

        val again = repository().state.value

        assertEquals(WalletPrices(AT, mapOf("bitcoin" to BTC_USD)), again.prices)
        assertEquals(1, again.readings.size)
    }

    /**
     * Signed out while an address is read, and the same address followed again for the next account: what the
     * refresh brings back is not kept for it, and no prices are fetched or kept for the old account's coins.
     */
    @Test fun whatARefreshBringsBackAfterSigningOutIsDropped() = runTest {
        val repository = repository()
        repository.add(GENESIS, "")
        repository.add(EVM, "")
        during = { address ->
            if (address.address == GENESIS) {
                repository.forgetAll()
                repository.add(GENESIS, "Next account")
            }
        }

        repository.refresh()

        val state = repository.state.value
        assertEquals(listOf("Next account"), state.addresses.map { it.name })
        assertEquals(emptyMap<String, AddressReading>(), state.readings)
        assertNull(state.prices)
        assertEquals(listOf(GENESIS), read)
        assertEquals(emptyList<Set<String>>(), asked)
        assertNull(WalletPrices.decode(priceStore.text))
    }

    /** Signed out while the last address is read: no prices are asked for the old account's coins. */
    @Test fun signingOutWhileTheLastAddressIsReadAsksNoPrices() = runTest {
        val repository = repository()
        repository.add(GENESIS, "")
        during = { repository.forgetAll() }

        repository.refresh()

        assertEquals(listOf(GENESIS), read)
        assertEquals(emptyList<Set<String>>(), asked)
        assertEquals(WalletsState(), repository.state.value)
    }

    /** Signed out while prices are fetched: the old account's prices are not kept. */
    @Test fun pricesFetchedAfterSigningOutAreDropped() = runTest {
        val repository = repository()
        repository.add(GENESIS, "")
        answer = { ids ->
            repository.forgetAll()
            priced(PRICES.filterKeys { it in ids })
        }

        repository.refresh()

        assertEquals(listOf(setOf("bitcoin")), asked)
        assertEquals(WalletsState(), repository.state.value)
        assertNull(WalletPrices.decode(priceStore.text))
    }

    @Test fun forgetAllForgetsAddressesReadingsAndPrices() = runTest {
        val repository = repository()
        repository.add(GENESIS, "")
        repository.refresh()

        repository.forgetAll()

        assertEquals(WalletsState(), repository.state.value)
        assertEquals(WalletsState(), repository().state.value)
    }

    /** Cancelled (the account's screen closes) while an address is read: the next one is not read. */
    @Test fun aCancelledRefreshStopsBeforeTheNextAddress() = runTest {
        val repository = repository()
        repository.add(GENESIS, "")
        repository.add(EVM, "")
        lateinit var refresh: Job
        during = { refresh.cancel() }

        refresh = launch { repository.refresh() }
        advanceUntilIdle()

        assertTrue(refresh.isCancelled)
        assertEquals(listOf(GENESIS), read)
        assertEquals(emptyList<Set<String>>(), asked)
        assertFalse(repository.state.value.refreshing)
    }

    /** An account is read by many questions: the one being read hears that the refresh was cancelled. */
    @Test fun aCancelledRefreshInterruptsTheReadingUnderWay() = runTest {
        val repository = repository()
        repository.add(GENESIS, "")
        lateinit var refresh: Job
        var interrupted = false
        during = {
            refresh.cancel()
            interrupted = Thread.currentThread().isInterrupted
        }

        refresh = launch { repository.refresh() }
        advanceUntilIdle()

        assertTrue(interrupted)
        assertFalse("The thread is given back clean", Thread.currentThread().isInterrupted)
    }

    @Test fun followingRenamingAndForgettingAreShownAtOnce() = runTest {
        val repository = repository()

        repository.add(GENESIS, "Cold")
        repository.add(SOLANA, "")
        repository.change { it.rename("1", "Vault") }
        repository.forget("2")

        assertEquals(listOf("Vault"), repository.state.value.addresses.map { it.name })
        assertEquals(listOf("Vault"), WalletBook(book).addresses.map { it.name })
    }

    /** Follows [typed] as one address of a new wallet. */
    private fun WalletRepository.add(typed: String, name: String) = follow(typed, name, WalletChoice.New(Wallet.OTHER))

    private companion object {
        const val WAIT_SECONDS = 10L
        const val OTHER_EVM = "0x00000000000000000000000000000000000000ff"
        const val AT = 1_765_641_600_000L
        const val BTC_USD = 92_480.5
        const val ETH_USD = 3_150.25
        const val GENESIS = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        const val EVM = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"
        const val SOLANA = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
        val USDC = Coin("USDC", "usd-coin", 6)
        val PRICES = mapOf("bitcoin" to BTC_USD, "ethereum" to ETH_USD, "usd-coin" to 1.0)
    }
}
