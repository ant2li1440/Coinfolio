package com.coinfolio.portfolio.data.wallets.moves

import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.AddressReading
import com.coinfolio.portfolio.data.wallets.Coin
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Holding
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.NetworkReading
import com.coinfolio.portfolio.data.wallets.WalletHistories
import com.coinfolio.portfolio.data.wallets.WalletSamples
import java.io.IOException
import java.math.BigDecimal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** When the last transfers of the followed addresses are asked for, and what is known without an answer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WalletMovesTest {
    @get:Rule val files = TemporaryFolder()

    private val bitcoin = FollowedAddress("a1", "", "bc1q", AddressKind.BITCOIN, "w1")
    private val ethereum = FollowedAddress("a2", "", "0x1", AddressKind.EVM, "w1")
    private val asked = mutableListOf<String>()
    private var now = START
    private var silent = false
    private var amount = BigDecimal.ONE
    private lateinit var histories: WalletHistories
    private lateinit var moves: WalletMoves

    private val teller = object : MoveTeller {
        override fun reads(address: FollowedAddress) = address.kind == AddressKind.BITCOIN

        override fun read(address: FollowedAddress): List<WalletMove> {
            asked += address.address
            if (silent) throw IOException("HTTP 503")
            return listOf(WalletMove(Network.BITCOIN, "t", now, Network.BITCOIN.coin, amount))
        }
    }

    @Before fun start() {
        histories = WalletHistories(files.newFolder("wallet-history"))
        moves = WalletMoves(teller, histories, WalletSamples.catalogue::coin, Dispatchers.Unconfined) { now }
    }

    private fun read(vararg addresses: FollowedAddress) = runBlocking { moves.read(addresses.toList()) }

    private fun known(address: FollowedAddress) = moves.state.value.getValue(address.address)

    private fun saw(address: FollowedAddress, at: Long, vararg held: Pair<Coin, String>) {
        val holdings = held.map { (coin, quantity) -> Holding(coin, BigDecimal(quantity)) }
        val network = Network.of(address.kind).first()
        histories.saw(address.id, AddressReading(at, listOf(NetworkReading.Read(network, holdings))))
    }

    @Test fun anAddressIsAskedForOnceInAWhile() {
        assertTrue(moves.stale(listOf(bitcoin)))
        read(bitcoin)
        assertFalse(moves.stale(listOf(bitcoin)))
        assertTrue("Another was not asked for", moves.stale(listOf(bitcoin, ethereum)))
        assertTrue(known(bitcoin).told)
        assertEquals(1, known(bitcoin).moves.size)

        now += WalletMoves.STALE_MILLIS
        read(bitcoin)
        assertEquals("Not yet", 1, asked.size)
        now++
        assertTrue(moves.stale(listOf(bitcoin)))
        read(bitcoin)
        assertEquals(2, asked.size)
    }

    /** Once the balances were read again the list is asked for again, and shown as it was until then. */
    @Test fun aNewReadingOfTheBalancesAsksAgain() {
        read(bitcoin)
        moves.age()
        assertTrue(moves.stale(listOf(bitcoin)))
        assertEquals(1, known(bitcoin).moves.size)
        assertTrue(known(bitcoin).told)
        amount = BigDecimal.TEN
        read(bitcoin)
        assertEquals(BigDecimal.TEN, known(bitcoin).moves.single().quantity)
    }

    /** What was told before stays when the network does not answer; it is not asked again and again. */
    @Test fun aSilentNetworkKeepsWhatItTold() {
        read(bitcoin)
        silent = true
        moves.age()
        read(bitcoin)
        assertTrue(known(bitcoin).failed)
        assertTrue(known(bitcoin).told)
        assertEquals(1, known(bitcoin).moves.size)
        assertFalse(moves.stale(listOf(bitcoin)))
        silent = false
        moves.age()
        assertTrue("Said until it answers", known(bitcoin).failed)
        read(bitcoin)
        assertFalse(known(bitcoin).failed)
    }

    /** One that never told anything is known by the balances, and that it did not answer is said. */
    @Test fun aNetworkSilentFromTheStartIsKnownByTheBalances() {
        saw(bitcoin, START - 2, Network.BITCOIN.coin to "1")
        saw(bitcoin, START - 1, Network.BITCOIN.coin to "0.75")
        silent = true
        read(bitcoin)
        val known = known(bitcoin)
        assertTrue(known.failed)
        assertFalse(known.told)
        val move = known.moves.single()
        assertEquals(0, BigDecimal("-0.25").compareTo(move.quantity))
        assertEquals(Network.BITCOIN, move.network)
        assertNull(move.id)
        assertEquals(START - 1, move.time)

        saw(bitcoin, START, Network.BITCOIN.coin to "0.5")
        moves.age()
        read(bitcoin)
        assertFalse("Still nobody told it", known(bitcoin).told)
        assertEquals("What was seen since is there too", 2, known(bitcoin).moves.size)
    }

    /**
     * What an address held when it was first read did not come then; after that each change is told, the newest first,
     * whichever of the networks it was on.
     */
    @Test fun changesOfTheBalancesAreMovesWhereNobodyTellsThem() {
        val usdt = WalletSamples.catalogue.coin("tether")!!
        saw(ethereum, START, Network.ETHEREUM.coin to "2")
        read(ethereum)
        assertEquals(emptyList<WalletMove>(), known(ethereum).moves)
        assertFalse(known(ethereum).failed)
        assertEquals("Nobody is asked", emptyList<String>(), asked)

        saw(ethereum, START + 10, Network.ETHEREUM.coin to "1.5", usdt to "900")
        saw(ethereum, START + 20, usdt to "900")
        moves.age()
        read(ethereum)
        val told = known(ethereum).moves.map { "${it.time - START} ${it.quantity.toDouble()} ${it.coin.ticker}" }
        assertEquals("20 -1.5 ETH", told.first())
        assertEquals(setOf("10 -0.5 ETH", "10 900.0 USDT"), told.drop(1).toSet())
        assertTrue(known(ethereum).moves.all { it.network == null && it.id == null })
    }

    /** A coin the app does not know any more has no ticker to be shown by. */
    @Test fun aCoinNobodyKnowsIsLeftOut() {
        saw(ethereum, START, Network.ETHEREUM.coin to "2")
        saw(ethereum, START + 10, Network.ETHEREUM.coin to "2", Coin("OLD", "gone-coin", 18) to "5")
        read(ethereum)
        assertEquals(emptyList<WalletMove>(), known(ethereum).moves)
    }

    @Test fun nothingIsKnownAfterSigningOut() {
        read(bitcoin)
        moves.forgetAll()
        assertEquals(emptyMap<String, AddressMoves>(), moves.state.value)
        assertTrue(moves.stale(listOf(bitcoin)))
    }

    private companion object {
        const val START = 1_800_000_000_000L
    }
}
