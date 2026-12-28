package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.wallets.WalletBook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The coins the user marks as staked: kept as written, each in its portfolio, and told of as a position. */
class OwnStakesTest {
    private class Memory(var text: String? = null) : WalletBook.Store {
        override fun read(): String? = text

        override fun write(text: String) {
            this.text = text
        }
    }

    private val memory = Memory()
    private val book = OwnStakeBook(memory)
    private val ether = OwnStake("", null, "ethereum", "ETH", 2.0, OwnTerms("Lido", 0.031, "2027-03-01", 0.05))
    private val solana = OwnStake("", "b1", "solana", "SOL", 12.5, OwnTerms())

    @Test fun marksComeBackAsTheyWereWritten() {
        book.save(ether)
        book.save(solana)
        val read = OwnStakeBook(Memory(memory.text))
        assertEquals(listOf(ether.copy(id = "1")), read.of(null))
        assertEquals(listOf(solana.copy(id = "2")), read.of("b1"))
        assertEquals(emptyList<OwnStake>(), read.of("b2"))
    }

    @Test fun aMarkIsReplacedAndRemovedById() {
        book.save(ether)
        book.save(ether)
        book.save(book.of(null)[0].copy(amount = 1.0))
        assertEquals(listOf("1" to 1.0, "2" to 2.0), book.of(null).map { it.id to it.amount })
        book.remove("1")
        book.save(ether)
        assertEquals(listOf("2", "3"), book.of(null).map { it.id })
    }

    @Test fun aDeletedPortfolioAndAnotherAccountTakeTheirMarksAway() {
        book.save(ether)
        book.save(solana)
        book.forget("b1")
        assertEquals(1 to 0, book.of(null).size to book.of("b1").size)
        book.forgetAll()
        assertFalse(memory.text!!.contains("ethereum"))
    }

    @Test fun thereIsRoomForAHundred() {
        repeat(OwnStakeBook.MAX - 1) { book.save(solana) }
        assertTrue(book.room())
        book.save(ether)
        assertFalse(book.room())
    }

    @Test fun aTextThatCannotBeReadIsNoMarks() {
        val later = """{"version":2,"stakes":[]}"""
        val cut = """{"version":1,"stakes":[{"id":"1"}]}"""
        for (text in listOf(null, "", "{", later, cut)) {
            assertEquals(emptyList<OwnStake>(), OwnStakeBook(Memory(text)).of(null))
        }
    }

    @Test fun aMarkIsAPositionThatAddsNothing() {
        val place = ether.place(3000.0)
        val stake = place.stakes.single()
        assertEquals(6000.0, stake.value!!, 1e-9)
        assertTrue(stake.position.inBalance)
        assertFalse(place.readings.single().adds)
        val sums = StakeSums(listOf(place, solana.place(null)), 0)
        assertEquals(186.0, sums.yearly!!, 1e-9)
        assertEquals(150.0, sums.rewarded!!, 1e-9)
        assertEquals(6000.0, sums.value, 1e-9)
        assertNull(solana.place(null).stakes.single().value)
    }
}
