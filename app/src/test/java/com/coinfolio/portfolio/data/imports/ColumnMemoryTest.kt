package com.coinfolio.portfolio.data.imports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The columns the user said trades files hold, kept for the next file whose names read the same. */
class ColumnMemoryTest {
    /** The text kept between imports, in memory. */
    private class Kept(var text: String? = null) : ColumnMemory.Store {
        override fun read(): String? = text

        override fun write(text: String) {
            this.text = text
        }
    }

    private val store = Kept()
    private val memory = ColumnMemory(store)

    /** A file whose «Amount» the app takes for the quantity, though the quantity is in «Filled». */
    private val amounts = CsvTable.parse(
        "Date(UTC),Pair,Side,Price,Filled,Amount\n2024-03-10 14:05:09,BTCUSDT,BUY,60000,0.01,600",
    )

    private fun guess(table: CsvTable): Columns = checkNotNull(Columns.guess(table))

    /** Each file's own names: «Note 3» for the file numbered 3. */
    private fun numbered(number: Int) = CsvTable.parse(
        "Date(UTC),Pair,Side,Price,Executed,Note $number\n2024-03-10 14:05:09,BTCUSDT,BUY,60000,0.01,x",
    )

    /**
     * The columns the user said are kept for the names of the file's row of names: the next file named the same,
     * trimmed and in any case, has them, its own row of names below a line of its own; a file named otherwise has none.
     */
    @Test fun theColumnsSaidAreKeptForTheNextFileNamedTheSame() {
        val said = guess(amounts).with(Role.QUANTITY, 4)
        assertEquals(5, guess(amounts).of(Role.QUANTITY))
        assertNull(memory.recall(amounts))
        memory.keep(amounts, said)
        val next = CsvTable.parse(
            "Exported 2024-04-01\n\" date(utc) \", PAIR,Side,Price,Filled,Amount\n" +
                "2024-04-01 10:00:00,ETHUSDT,SELL,3000,1,3000",
        )
        assertEquals(Columns(1, said.roles, said.fixed), memory.recall(next))
        assertEquals(said, ColumnMemory(Kept(store.text)).recall(amounts))
        val other = CsvTable.parse("Date(UTC),Pair,Side,Price,Filled,Total\n2024-03-10 14:05:09,BTCUSDT,BUY,60000,1,6")
        assertNull(memory.recall(other))
    }

    /** What every row holds is kept too: every trade a sale, every price in euros. */
    @Test fun whatEveryRowHoldsIsKept() {
        val coins = CsvTable.parse("Date,Coin,Price,Quantity\n2024-03-10,BTC,50000,0.02")
        val said = guess(coins).fixing(Role.QUOTE, "EUR").fixing(Role.SIDE, "sell")
        memory.keep(coins, said)
        val recalled = memory.recall(coins)
        assertEquals(said, recalled)
        assertEquals(mapOf(Role.QUOTE to "EUR", Role.SIDE to "sell"), recalled?.fixed)
    }

    /** Columns the app guesses by itself are not kept, and forget what was kept for those names. */
    @Test fun theAppsOwnGuessIsNotKept() {
        memory.keep(amounts, guess(amounts))
        assertEquals("", store.text)
        memory.keep(amounts, guess(amounts).with(Role.QUANTITY, 4))
        memory.keep(numbered(1), guess(numbered(1)).with(Role.ID, 5))
        memory.keep(amounts, guess(amounts))
        assertNull(memory.recall(amounts))
        assertEquals(5, memory.recall(numbered(1))?.of(Role.ID))
    }

    /** A file whose rows name no columns is not kept: nothing would tell the next one is the same. */
    @Test fun aFileNamingNoColumnIsNotKept() {
        val unnamed = CsvTable.parse("2024-03-10 14:05:09,BTCUSDT,BUY,60000,0.01")
        val roles = mapOf(Role.TIME to 0, Role.PAIR to 1, Role.SIDE to 2, Role.PRICE to 3, Role.QUANTITY to 4)
        memory.keep(unnamed, Columns(Columns.NONE, roles))
        assertNull(store.text)
        assertNull(memory.recall(unnamed))
    }

    /** Twenty files are kept at most: the one imported longest ago goes, a file imported again is the latest. */
    @Test fun atMostTwentyFilesAreKeptTheLastImportedFirst() {
        for (number in 0..20) memory.keep(numbered(number), guess(numbered(number)).with(Role.ID, 5))
        assertNull(memory.recall(numbered(0)))
        assertEquals((1..20).map { 5 }, (1..20).map { memory.recall(numbered(it))?.of(Role.ID) })
        memory.keep(numbered(1), guess(numbered(1)).with(Role.ID, 5))
        memory.keep(numbered(21), guess(numbered(21)).with(Role.ID, 5))
        assertEquals(5, memory.recall(numbered(1))?.of(Role.ID))
        assertNull(memory.recall(numbered(2)))
        assertEquals(20, store.text?.lines()?.size)
    }

    /**
     * Names and values with the marks the text is kept with come back as they were; a line that cannot be read, of an
     * older app or damaged, is passed over and the others are read.
     */
    @Test fun anyNamesComeBackAndLinesThatCannotBeReadArePassedOver() {
        val marked = CsvTable.parse(
            "\"Time, UTC\",Pair,\"Side=%\",Price,Quantity,\"Fee\npaid\"\n2024-03-10 14:05:09,BTCUSDT,BUY,60000,0.01,1",
        )
        val said = Columns(
            0,
            mapOf(Role.TIME to 0, Role.PAIR to 1, Role.PRICE to 3, Role.QUANTITY to 4, Role.FEE to 5),
            mapOf(Role.SIDE to "a,b=c\t%"),
        )
        memory.keep(marked, said)
        assertEquals(said, memory.recall(marked))
        assertEquals(listOf("Time, UTC", "Fee\npaid"), marked.rows[0].let { listOf(it[0], it[5]) })
        val line = store.text.orEmpty()
        val names = line.substringBefore("\t")
        val damaged = listOf(
            "not a line of columns",
            "$names\tTIME=a\t",
            "$names\tTIME=-1\t",
            "$names\tNOT_A_ROLE=1\t",
            "$names\tTIME=0\tQUOTE",
            "$names\tTIME=0\tQUOTE=%zz",
            "%zz\tTIME=0\t",
            line.replace("\t", " "),
        )
        assertEquals(said, ColumnMemory(Kept((damaged + line).joinToString("\n"))).recall(marked))
        assertNull(ColumnMemory(Kept(damaged.joinToString("\n"))).recall(marked))
    }
}
