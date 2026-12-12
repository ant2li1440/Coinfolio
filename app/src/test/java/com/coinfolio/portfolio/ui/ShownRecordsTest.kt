package com.coinfolio.portfolio.ui

import org.junit.Assert.assertSame
import org.junit.Test

/** Each stored record is paired with the one the pages show for it, at its place and with its id; or kept as stored. */
class ShownRecordsTest {
    private class Record(val id: String, val amount: Double)

    private val stored = listOf(Record("a", 1.0), Record("b", 2.0), Record("c", 3.0))

    private fun counted(vararg ids: String) = ids.mapIndexed { i, id -> Record(id, (i + 1) * .8) }

    @Test fun eachRecordIsPairedWithTheOneAtItsPlace() {
        val shown = counted("a", "b", "c")
        val records = ShownRecords(stored, shown) { it.id }
        for (i in stored.indices) assertSame(shown[i], records.of(stored[i]))
    }

    @Test fun aRecordWhoseIdDiffersAtItsPlaceIsShownAsStored() {
        val shown = counted("a", "x", "c")
        val records = ShownRecords(stored, shown) { it.id }
        assertSame(shown[0], records.of(stored[0]))
        assertSame(stored[1], records.of(stored[1]))
        assertSame(shown[2], records.of(stored[2]))
    }

    @Test fun listsOfAnotherLengthAreShownAsStored() {
        for (shown in listOf(counted("a", "b"), counted("a", "b", "c", "d"), emptyList())) {
            val records = ShownRecords(stored, shown) { it.id }
            for (record in stored) assertSame(record, records.of(record))
        }
    }

    @Test fun theSameListAndARecordFromElsewhereAreShownAsTheyAre() {
        val same = ShownRecords(stored, stored) { it.id }
        for (record in stored) assertSame(record, same.of(record))
        // Paired by the record itself, not by its id.
        val other = Record("a", 1.0)
        assertSame(other, ShownRecords(stored, counted("a", "b", "c")) { it.id }.of(other))
    }
}
