package com.coinfolio.portfolio.data.nft

import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.coinfolio.portfolio.data.wallets.WalletTransport
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is known of the collectibles, and where the user wants them shown. */
class NftBookTest {
    private class Memory(var text: String? = null) : WalletBook.Store {
        override fun read() = text

        override fun write(text: String) {
            this.text = text
        }
    }

    private class Source(var answer: (FollowedAddress) -> NftFinds) : NftSource {
        val asked = mutableListOf<String>()

        override fun reads(address: FollowedAddress) = address.kind != AddressKind.BITCOIN

        override fun read(address: FollowedAddress): NftFinds {
            synchronized(asked) { asked += address.id }
            return answer(address)
        }
    }

    private var now = 1_000_000L
    private val memory = Memory()
    private val source = Source { NftFinds(listOf(item("Cat", "cats"), item("Airdrop", "bait"))) }
    private val book = NftBook(source, memory, Dispatchers.Unconfined) { now }
    private val sol = followed("1", AddressKind.SOLANA)
    private val sui = followed("2", AddressKind.SUI)

    private fun followed(id: String, kind: AddressKind) = FollowedAddress(id, "", "address-$id", kind, "w")

    private fun item(name: String, collection: String) = Nft(Network.SOLANA, name, NftCollection(collection), name)

    private fun read(vararg addresses: FollowedAddress, again: Boolean = false) =
        runBlocking { book.read(addresses.toList(), again) }

    private fun places() = book.state.value.run { found.getValue("1").items.map { place(it) } }

    @Test fun whatLooksLikeBaitGoesApartUntilTheUserSaysOtherwise() {
        read(sol)
        assertEquals(listOf(NftPlace.GALLERY, NftPlace.APART), places())
        book.put("SOLANA:bait", NftPlace.GALLERY)
        book.put("SOLANA:cats", NftPlace.APART)
        assertEquals(listOf(NftPlace.APART, NftPlace.GALLERY), places())

        val again = NftBook(source, memory, Dispatchers.Unconfined) { now }
        assertEquals("kept for the next start", book.state.value.places, again.state.value.places)
    }

    @Test fun asksAgainOnlyAfterAWhileOrWhenTold() {
        assertTrue(book.stale(listOf(sol, sui)))
        read(sol, sui, followed("3", AddressKind.BITCOIN))
        assertEquals(listOf("1", "2"), source.asked.sorted())
        read(sol, sui)
        assertEquals(2, source.asked.size)
        assertFalse(book.stale(listOf(sol, sui, followed("3", AddressKind.BITCOIN))))
        read(sol, again = true)
        assertEquals(3, source.asked.size)
        now += NftBook.STALE_MILLIS + 1
        assertTrue(book.stale(listOf(sui)))
        assertFalse(book.state.value.reading)
    }

    @Test fun aFailureKeepsWhatWasFoundBefore() {
        read(sol)
        source.answer = { throw IOException("No answer") }
        read(sol, sui, again = true)
        val found = book.state.value.found
        assertEquals(2 to true, found.getValue("1").run { items.size to failed })
        assertEquals(0 to true, found.getValue("2").run { items.size to failed })
    }

    @Test fun signingOutForgetsEverythingAndWhatIsStillBeingRead() {
        book.put("SOLANA:cats", NftPlace.APART)
        source.answer = { NftFinds(listOf(item("Cat", "cats"))).also { book.forgetAll() } }
        read(sol)
        assertEquals(NftsState(), book.state.value)
        assertEquals(NftPlaces.encode(emptyMap()), memory.text)
    }

    @Test fun aTextThatCannotBeReadIsNoChoice() {
        assertEquals(emptyMap<String, NftPlace>(), NftPlaces.decode(null))
        assertEquals(emptyMap<String, NftPlace>(), NftPlaces.decode("""{"version":2,"places":{"a":"APART"}}"""))
        val odd = """{"version":1,"places":{"a":"APART","b":"ELSEWHERE","c":5}}"""
        assertEquals(mapOf("a" to NftPlace.APART), NftPlaces.decode(odd))
    }

    @Test fun onlyNetworksThatTellAreAsked() {
        val reader = NftReader(object : WalletTransport {
            override fun get(url: String): String = throw AssertionError(url)

            override fun post(url: String, json: String): String = throw AssertionError(url)
        })
        val told = AddressKind.entries.filter { reader.reads(followed("1", it)) }
        assertEquals(
            setOf(AddressKind.SOLANA, AddressKind.SUI, AddressKind.APTOS, AddressKind.CARDANO, AddressKind.XRP),
            told.toSet(),
        )
        assertEquals(NftFinds(emptyList()), reader.read(followed("1", AddressKind.BITCOIN)))
    }
}
