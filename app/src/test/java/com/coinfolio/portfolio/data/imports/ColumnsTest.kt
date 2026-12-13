package com.coinfolio.portfolio.data.imports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The names of a trades file's columns found, and what each column holds guessed from its name. */
class ColumnsTest {
    private fun table(vararg rows: List<String>) = CsvTable(',', rows.toList())

    private val trade = listOf("2024-03-10 12:00:00", "BTCUSDT", "BUY", "64000", "0.01", "640", "0.64", "USDT")

    @Test fun theNamesAreFoundUnderTitleLines() {
        val columns = Columns.guess(
            table(
                listOf("Trade history"),
                listOf("Exported", "2024-03-11"),
                listOf("Date", "Pair", "Side", "Price", "Quantity", "Total", "Fee", "Fee Currency"),
                trade,
            ),
        )
        val roles = mapOf(
            Role.TIME to 0, Role.PAIR to 1, Role.SIDE to 2, Role.PRICE to 3, Role.QUANTITY to 4, Role.TOTAL to 5,
            Role.FEE to 6, Role.FEE_ASSET to 7,
        )
        assertEquals(Columns(2, roles), columns)
        assertEquals(emptyList<Role>(), columns?.missing())
    }

    @Test fun namesAreReadWhateverTheirCaseSpacesAndBrackets() {
        val names = listOf(
            "DATE (UTC)", " Trading pair ", "Buy/Sell", "Avg. Price", "Filled Qty", "Fee coin", "Trade ID",
        )
        val columns = Columns.guess(table(names))
        val roles = mapOf(
            Role.TIME to 0, Role.PAIR to 1, Role.SIDE to 2, Role.PRICE to 3, Role.QUANTITY to 4, Role.FEE_ASSET to 5,
            Role.ID to 6,
        )
        assertEquals(Columns(0, roles), columns)
    }

    @Test fun russianNames() {
        val names = listOf(
            "Дата и время", "Пара", "Операция", "Цена", "Количество", "Сумма", "Комиссия", "Валюта комиссии",
        )
        val columns = Columns.guess(table(names))
        val roles = mapOf(
            Role.TIME to 0, Role.PAIR to 1, Role.SIDE to 2, Role.PRICE to 3, Role.QUANTITY to 4, Role.TOTAL to 5,
            Role.FEE to 6, Role.FEE_ASSET to 7,
        )
        assertEquals(Columns(0, roles), columns)
    }

    @Test fun theCoinAndItsQuoteInColumnsOfTheirOwn() {
        val names = listOf("Timestamp", "Transaction Type", "Asset", "Quantity", "Price Currency", "Subtotal", "Fees")
        val columns = Columns.guess(table(names))
        val roles = mapOf(
            Role.TIME to 0, Role.SIDE to 1, Role.BASE to 2, Role.QUANTITY to 3, Role.QUOTE to 4, Role.TOTAL to 5,
            Role.FEE to 6,
        )
        assertEquals(Columns(0, roles), columns)
        assertEquals(emptyList<Role>(), columns?.missing())
    }

    /** A subtotal is before the fee, as a trade counts it apart; a total may include it. */
    @Test fun ofTwoNamesForOneRoleTheMoreTellingWins() {
        val columns = Columns.guess(table(listOf("Time", "Symbol", "Side", "Quantity", "Total", "Subtotal")))
        assertEquals(5, columns?.of(Role.TOTAL))
        val twice = Columns.guess(table(listOf("Time", "Symbol", "Side", "Quantity", "Price", "Price")))
        assertEquals(4, twice?.of(Role.PRICE))
        val amount = Columns.guess(table(listOf("Time", "Symbol", "Side", "Amount", "Quantity")))
        assertEquals(4, amount?.of(Role.QUANTITY))
    }

    @Test fun aNameStartingWithATimeIsTheTimeWhenNoneIsNamedExactly() {
        assertEquals(0, Columns.guess(table(listOf("Time(UTC+08:00)", "Pair", "Side")))?.of(Role.TIME))
        assertEquals(0, Columns.guess(table(listOf("Дата сделки", "Пара", "Тип")))?.of(Role.TIME))
        assertEquals(2, Columns.guess(table(listOf("Time zone", "Pair", "Date")))?.of(Role.TIME))
    }

    /** Of rows with as many names, the first is the header: one further down may be a second table. */
    @Test fun theRowWithTheMostNamesIsTheHeader() {
        val columns = Columns.guess(
            table(
                listOf("Pair", "BTCUSDT"),
                listOf("Date", "Side", "Price", "Amount"),
                listOf("Date", "Side", "Price", "Amount", "Fee"),
                listOf("2024-03-10", "SELL", "64000", "0.01"),
                listOf("Time", "Type", "Price", "Size", "Commission"),
            ),
        )
        assertEquals(2, columns?.header)
    }

    @Test fun aFileWithoutNamesHasNoColumns() {
        assertNull(Columns.guess(table(trade, trade)))
        assertNull(Columns.guess(table(listOf("Date", "Note", "Comment"), trade)))
        assertNull(Columns.guess(table()))
    }

    @Test fun namesFurtherDownThanTwentyRowsAreNotLookedFor() {
        val rows = List(20) { listOf("note $it") } + listOf(listOf("Date", "Pair", "Side"))
        assertNull(Columns.guess(CsvTable(',', rows)))
        assertEquals(19, Columns.guess(CsvTable(',', rows.drop(1)))?.header)
    }

    @Test fun whatIsMissingForTrades() {
        assertEquals(
            listOf(Role.TIME, Role.PAIR, Role.SIDE, Role.QUANTITY, Role.PRICE),
            Columns(0, emptyMap()).missing(),
        )
        val withBase = mapOf(Role.TIME to 0, Role.BASE to 1, Role.SIDE to 2, Role.QUANTITY to 3, Role.TOTAL to 4)
        assertEquals(listOf(Role.QUOTE), Columns(0, withBase).missing())
        val withQuote = mapOf(Role.TIME to 0, Role.QUOTE to 1, Role.SIDE to 2, Role.QUANTITY to 3, Role.PRICE to 4)
        assertEquals(listOf(Role.BASE), Columns(0, withQuote).missing())
        val withPair = Columns(0, mapOf(Role.TIME to 0, Role.PAIR to 1, Role.SIDE to 2, Role.QUANTITY to 3))
        assertEquals(listOf(Role.PRICE), withPair.missing())
    }

    @Test fun theUserPutsARoleInAnotherColumn() {
        val columns = Columns(0, mapOf(Role.TIME to 0, Role.PAIR to 1, Role.QUANTITY to 2, Role.TOTAL to 3))
        // The column that held the total holds the quantity; the total is in none.
        val moved = mapOf(Role.TIME to 0, Role.PAIR to 1, Role.QUANTITY to 3)
        assertEquals(Columns(0, moved), columns.with(Role.QUANTITY, 3))
        val none = mapOf(Role.TIME to 0, Role.PAIR to 1, Role.TOTAL to 3)
        assertEquals(Columns(0, none), columns.with(Role.QUANTITY, null))
        assertEquals(
            Columns(0, mapOf(Role.TIME to 0, Role.PAIR to 1, Role.QUANTITY to 2, Role.TOTAL to 3, Role.SIDE to 4)),
            columns.with(Role.SIDE, 4),
        )
    }

    /** What the user may choose from for a role missing: the columns named but holding nothing, and a value of each. */
    @Test fun theColumnsLeftAndTheirFirstValues() {
        val table = table(
            listOf("Exported 2024-03-11"),
            listOf("Date", "Pair", "Kurs", "", "Side"),
            listOf("2024-03-10", "BTCUSDT", "", "  0.5 ", "BUY", "extra"),
            listOf("2024-03-11", "ETHUSDT", "3000"),
        )
        val columns = Columns(1, mapOf(Role.TIME to 0, Role.PAIR to 1, Role.SIDE to 4))
        // Columns past the names are not offered: the file does not name them.
        assertEquals(listOf(2, 3), columns.free(table))
        assertEquals(listOf(3), columns.with(Role.PRICE, 2).free(table))
        assertEquals(listOf(0, 1, 2, 3, 4), Columns(1, emptyMap()).free(table))
        // The first value below the names, trimmed; a blank cell or a short row is passed over.
        assertEquals("3000", columns.sample(table, 2))
        assertEquals("0.5", columns.sample(table, 3))
        assertEquals("2024-03-10", columns.sample(table, 0))
        assertEquals("extra", columns.sample(table, 5))
        assertNull(columns.sample(table, 6))
        assertNull(Columns(3, emptyMap()).sample(table, 0))
    }

    /** A role the user says is the same in every row is not missing, and leaves once a column is given for it. */
    @Test fun aRoleFixedForEveryRowIsNotMissing() {
        val columns = Columns(0, mapOf(Role.TIME to 0, Role.BASE to 1, Role.PRICE to 2, Role.QUANTITY to 3))
        assertEquals(listOf(Role.QUOTE, Role.SIDE), columns.missing())
        val fixed = columns.fixing(Role.QUOTE, "USD").fixing(Role.SIDE, "buy")
        assertEquals(emptyList<Role>(), fixed.missing())
        assertEquals(mapOf(Role.QUOTE to "USD", Role.SIDE to "buy"), fixed.fixed)
        assertNull(fixed.of(Role.SIDE))
        // The quote alone fixed: the coin is still missing.
        val sides = mapOf(Role.TIME to 0, Role.SIDE to 1, Role.PRICE to 2, Role.QUANTITY to 3)
        assertEquals(listOf(Role.BASE), Columns(0, sides).fixing(Role.QUOTE, "EUR").missing())
        // A column given for a fixed role takes its place; fixed again, the role leaves its column.
        val given = fixed.with(Role.SIDE, 4)
        assertEquals(Columns(0, columns.roles + (Role.SIDE to 4), mapOf(Role.QUOTE to "USD")), given)
        val sold = mapOf(Role.QUOTE to "USD", Role.SIDE to "sell")
        assertEquals(Columns(0, columns.roles, sold), given.fixing(Role.SIDE, "sell"))
    }

    /** All the columns of a file; a market given one way leaves the way it was given before. */
    @Test fun allTheColumnsAndTheMarketGivenOneWayOnly() {
        val table = table(listOf("Date", "Symbol", "Quote", "Side"), listOf("2024-03-10", "BTC", "USDT", "BUY", "x"))
        val pair = Columns(0, mapOf(Role.TIME to 0, Role.PAIR to 1, Role.QUOTE to 2))
        assertEquals(listOf(0, 1, 2, 3), pair.all(table))
        assertEquals(listOf(0, 1, 2, 3, 4), Columns.UNNAMED.all(table))
        // Only the coin in the pair's column: the pair leaves, the quote stays.
        assertEquals(Columns(0, mapOf(Role.TIME to 0, Role.QUOTE to 2, Role.BASE to 1)), pair.with(Role.BASE, 1))
        // A pair leaves the coin and its quote, in a column or for every row.
        val coin = Columns(0, mapOf(Role.TIME to 0, Role.BASE to 1), mapOf(Role.QUOTE to "USD"))
        assertEquals(Columns(0, mapOf(Role.TIME to 0, Role.PAIR to 2)), coin.with(Role.PAIR, 2))
        // The quote for every row leaves a pair.
        assertEquals(Columns(0, mapOf(Role.TIME to 0), mapOf(Role.QUOTE to "EUR")), pair.fixing(Role.QUOTE, "EUR"))
    }

    /**
     * A file naming no column: each column of its widest row may be chosen, with its value from the first row on. A row
     * the user says names the columns is read as the names found are.
     */
    @Test fun theColumnsOfAFileNamingNoneOrNamingThemInARowTheUserSays() {
        val table = table(
            listOf("2024-03-10", "BTCUSDT", "BUY"),
            listOf("2024-03-11", "ETHUSDT", "SELL", "0.5", "1500"),
            listOf("Zeit", "Date", "Kurs", "Side"),
        )
        val unnamed = Columns.UNNAMED
        assertEquals(Columns(Columns.NONE, emptyMap()), unnamed)
        assertEquals(emptyList<String>(), unnamed.names(table))
        assertEquals(listOf(0, 1, 2, 3, 4), unnamed.free(table))
        assertEquals(listOf(0, 2, 3, 4), unnamed.with(Role.PAIR, 1).free(table))
        assertEquals("2024-03-10", unnamed.sample(table, 0))
        assertEquals("0.5", unnamed.sample(table, 3))
        val named = Columns.namedIn(table, 2)
        assertEquals(Columns(2, mapOf(Role.TIME to 1, Role.SIDE to 3)), named)
        assertEquals(listOf("Zeit", "Date", "Kurs", "Side"), named.names(table))
        assertEquals(listOf(0, 2), named.free(table))
        assertEquals(Columns(0, emptyMap()), Columns.namedIn(table, 0))
        assertEquals(emptyList<Int>(), unnamed.free(CsvTable(',', emptyList())))
    }
}
