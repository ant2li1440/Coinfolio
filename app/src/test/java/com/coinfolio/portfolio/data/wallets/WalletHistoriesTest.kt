package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.EarnKind
import java.io.File
import java.math.BigDecimal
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
 * What followed addresses held over time: a reading is kept when it shows a change, and once a day without one; one
 * that lacks a network's answer says nothing; and nothing is left of an address that is followed no more.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WalletHistoriesTest {
    @get:Rule val folder = TemporaryFolder()

    private class Memory(var text: String? = null) : WalletBook.Store {
        override fun read() = text

        override fun write(text: String) {
            this.text = text
        }
    }

    private val directory by lazy { File(folder.root, "wallets") }
    private val histories by lazy { WalletHistories(directory) }
    private val usdt = Coin("USDT", "tether", 6)

    private fun held(coin: Coin, amount: String) = Holding(coin, BigDecimal(amount))

    private fun read(network: Network, vararg held: Holding) = NetworkReading.Read(network, held.toList())

    private fun failed(network: Network, last: LastRead? = null) = NetworkReading.Failed(network, "no answer", last)

    private fun said(id: String = "1") = histories.of(id).sightings.map { sighting ->
        "${(sighting.at - NOW) / HOUR}h: " + sighting.changed.entries.joinToString { "${it.key} ${it.value.quantity}" }
    }

    private fun saw(hours: Long, vararg networks: NetworkReading, id: String = "1") =
        histories.saw(id, AddressReading(NOW + hours * HOUR, networks.toList()))

    @Test fun eachCoinIsCountedOnAllNetworksTogether() {
        saw(0, read(Network.ETHEREUM, held(Network.ETHEREUM.coin, "1.5"), held(usdt, "10")),
            read(Network.ARBITRUM, held(Network.ETHEREUM.coin, "0.25"), held(usdt, "0")))

        assertEquals(listOf("0h: ethereum 1.75, tether 10.0"), said())
    }

    /** What is staked is held; one that could not be read for long says nothing, as a network that did not answer. */
    @Test fun whatIsStakedIsHeld() {
        fun solana(failure: String?, hours: Long) = NetworkReading.Read(
            Network.SOLANA, listOf(held(Network.SOLANA.coin, "1")),
            stakes = StakeReading(
                listOf(StakedPart(BigDecimal("4"), EarnKind.STAKING)), over = true, failure, NOW + hours * HOUR,
            ),
        )
        saw(0, solana(null, 0))
        assertFalse(saw(6, solana("HTTP 429", 0)))
        assertFalse(saw(30, solana("HTTP 429", 0)))
        assertEquals(listOf("0h: solana 5.0"), said())
        assertTrue(saw(30, solana("HTTP 429", 20)))
    }

    @Test fun aChangeIsKeptAtOnceAndNoChangeOnceADay() {
        saw(0, read(Network.BITCOIN, held(Network.BITCOIN.coin, "1")))
        saw(6, read(Network.BITCOIN, held(Network.BITCOIN.coin, "1")))
        saw(7, read(Network.BITCOIN, held(Network.BITCOIN.coin, "0.4")))
        saw(26, read(Network.BITCOIN, held(Network.BITCOIN.coin, "0.4")))
        saw(27, read(Network.BITCOIN, held(Network.BITCOIN.coin, "0.4")))
        saw(28, read(Network.BITCOIN))

        assertEquals(listOf("0h: bitcoin 1.0", "7h: bitcoin 0.4", "27h: ", "28h: bitcoin 0.0"), said())
        assertEquals("What was kept is there when the app starts again", said().size,
            WalletHistories(directory).of("1").sightings.size)
    }

    @Test fun anEmptyAddressWasReadToo() {
        saw(0, read(Network.BITCOIN))
        saw(1, read(Network.BITCOIN))

        assertEquals(listOf("0h: "), said())
    }

    @Test fun aNetworkThatDoesNotAnswerSaysNothing() {
        val bitcoin = held(Network.ETHEREUM.coin, "2")
        saw(0, read(Network.ETHEREUM, bitcoin), failed(Network.BASE))
        assertEquals("Base never answered: more may be there", emptyList<String>(), said())

        fun last(hours: Long) = LastRead(NOW + hours * HOUR, listOf(held(Network.ETHEREUM.coin, "3")))
        saw(12, read(Network.ETHEREUM, bitcoin), failed(Network.BASE, last(0)))
        assertEquals("What it held half a day ago counts", listOf("12h: ethereum 5.0"), said())

        val later = AddressReading(NOW + 12 * HOUR + 1, listOf(read(Network.ETHEREUM), failed(Network.BASE, last(0))))
        histories.saw("1", later)
        assertEquals("And no longer", 1, said().size)
    }

    @Test fun eachAddressHasItsOwn() {
        saw(0, read(Network.BITCOIN, held(Network.BITCOIN.coin, "1")))
        saw(1, read(Network.BITCOIN, held(Network.BITCOIN.coin, "2")), id = "2")

        histories.forget("1")

        assertEquals(emptyList<String>(), said("1"))
        assertEquals(listOf("1h: bitcoin 2.0"), said("2"))
        saw(0, read(Network.BITCOIN), id = "3")
        histories.forgetAll()
        assertEquals(0, said("2").size + said("3").size)
        assertEquals("No file is left", emptyList<String>(), directory.list().orEmpty().toList())
    }

    @Test fun aFileThatCannotBeWrittenLeavesTheReadingUnkept() {
        val file = folder.newFile("not a directory")

        WalletHistories(file).saw("1", AddressReading(NOW, listOf(read(Network.BITCOIN))))

        assertEquals(0, WalletHistories(file).of("1").sightings.size)
        WalletHistories(file).forgetAll()
        assertTrue(file.exists())
    }

    private val book by lazy { WalletBook(Memory(), histories) }

    private fun follow(address: String): FollowedAddress {
        val followed = book.follow(address, "", WalletChoice.New(Wallet.LEDGER))
        return (followed as WalletBook.Follow.Followed).address
    }

    private fun reading(hours: Long, amount: String) =
        AddressReading(NOW + hours * HOUR, listOf(read(Network.BITCOIN, held(Network.BITCOIN.coin, amount))))

    @Test fun theBookKeepsWhatItsAddressesHeld() {
        val first = follow(BITCOIN)
        book.keep(first, reading(0, "1"))
        book.keep(first, AddressReading(NOW + HOUR, listOf(failed(Network.BITCOIN))))
        book.keep(first, reading(2, "3"))

        assertEquals("With what was known of a network that failed", listOf("0h: bitcoin 1.0", "2h: bitcoin 3.0"),
            said(first.id))
        assertFalse("The address is in no file", directory.walk().filter { it.isFile }.any {
            BITCOIN in it.readText() || BITCOIN in it.name
        })
    }

    /** A change on one network is seen while another is silent: that one holds what it held an hour ago. */
    @Test fun theBookKnowsWhatASilentNetworkHeld() {
        fun ether(network: Network, amount: String) = read(network, held(Network.ETHEREUM.coin, amount))
        val address = follow(EVM)
        book.keep(address, AddressReading(NOW, listOf(ether(Network.ETHEREUM, "1"), ether(Network.BASE, "2"))))

        val now = listOf(ether(Network.ETHEREUM, "1.5"), failed(Network.BASE))
        book.keep(address, AddressReading(NOW + HOUR, now))

        assertEquals(listOf("0h: ethereum 3.0", "1h: ethereum 3.5"), said(address.id))
    }

    @Test fun nothingIsLeftOfAnAddressFollowedNoMore() {
        val first = follow(BITCOIN)
        val second = follow(OTHER)
        for (address in listOf(first, second)) book.keep(address, reading(0, "1"))

        book.rename(second.id, "Safe")
        assertEquals("A new name changes nothing", 1, said(second.id).size)
        book.forget(second.id)
        assertEquals(emptyList<String>(), said(second.id))
        assertEquals(1, said(first.id).size)
        book.keep(second, reading(1, "1"))
        assertEquals("A reading that comes after is not kept", emptyList<String>(), said(second.id))

        histories.saw(second.id, reading(1, "9"))
        assertEquals("The next address gets the same id", second.id, follow(OTHER).id)
        assertEquals("And nothing that was left under it", emptyList<String>(), said(second.id))

        book.disconnect(first.owner)
        assertEquals(emptyList<String>(), said(first.id))
        book.keep(book.addresses.single(), reading(2, "1"))
        histories.saw("77", reading(1, "9"))
        book.forgetAll()
        assertEquals("Another account signs in", emptyList<String>(), directory.list().orEmpty().toList())
    }

    private companion object {
        const val HOUR = 3_600_000L
        const val NOW = 1_800_000_000_000L
        const val BITCOIN = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
        const val OTHER = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        const val EVM = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"
    }
}
