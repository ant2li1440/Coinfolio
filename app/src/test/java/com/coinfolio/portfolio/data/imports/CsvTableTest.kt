package com.coinfolio.portfolio.data.imports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** CSV as exchanges and spreadsheets write it, read into rows of fields; what the columns mean is not known here. */
class CsvTableTest {
    @Test fun aCommaFileIsReadRowByRow() {
        val text = "Date(UTC),Pair,Side\r\n2024-03-01 10:00:00,BTCUSDT,BUY\r\n2024-03-02 11:30:00,ETHUSDT,SELL\r\n"
        val table = CsvTable.parse(text)
        assertEquals(',', table.separator)
        assertEquals(
            listOf(
                listOf("Date(UTC)", "Pair", "Side"),
                listOf("2024-03-01 10:00:00", "BTCUSDT", "BUY"),
                listOf("2024-03-02 11:30:00", "ETHUSDT", "SELL"),
            ),
            table.rows,
        )
    }

    @Test fun aQuotedFieldKeepsSeparatorsQuotesAndLineBreaks() {
        val text = "note,amount\n\"bought, at last\",\"1,5\"\n\"said \"\"hold\"\"\",2\n\"two\nlines\",3"
        val table = CsvTable.parse(text)
        assertEquals(
            listOf(
                listOf("note", "amount"),
                listOf("bought, at last", "1,5"),
                listOf("said \"hold\"", "2"),
                listOf("two\nlines", "3"),
            ),
            table.rows,
        )
    }

    /** Each row knows the line of the file it starts on: lines with nothing in them and quoted line breaks count. */
    @Test fun eachRowKnowsTheLineItStartsOn() {
        for (end in listOf("\n", "\r\n", "\r")) {
            val lines = listOf("Exported", "", "Date,Note", "2024-03-10,\"two", "lines\"", " , ", "", "2024-03-11,x")
            val table = CsvTable.parse(lines.joinToString(end))
            assertEquals(4, table.rows.size)
            val starts = table.rows.indices.map(table::lineOf)
            assertEquals("lines ending in ${end.map { it.code }}", listOf(1, 3, 4, 8), starts)
        }
        assertEquals(listOf(1, 2), CsvTable.parse("\uFEFFa,b\nc,d\n").let { t -> t.rows.indices.map(t::lineOf) })
    }

    /** A table made from its rows alone has a row on each line; it cannot be given lines for other rows. */
    @Test fun aTableMadeFromRowsHasOneOnEachLine() {
        val rows = listOf(listOf("a"), listOf("b"))
        assertEquals(listOf(1, 2), CsvTable(',', rows).let { t -> t.rows.indices.map(t::lineOf) })
        assertThrows(IllegalArgumentException::class.java) { CsvTable(',', rows, listOf(1)) }
    }

    @Test fun spacesAroundAFieldAreDroppedButNotInsideQuotes() {
        val table = CsvTable.parse("a , b,\" c \" ,  \"d\"\n")
        assertEquals(listOf(listOf("a", "b", " c ", "d")), table.rows)
    }

    @Test fun theByteOrderMarkAndEmptyLinesAreNotRows() {
        val table = CsvTable.parse("\uFEFFPair,Side\n\n,\nBTCUSDT,BUY\n  \n")
        assertEquals(listOf(listOf("Pair", "Side"), listOf("BTCUSDT", "BUY")), table.rows)
    }

    @Test fun emptyFieldsKeepTheirPlace() {
        assertEquals(listOf(listOf("a", "", "c", "")), CsvTable.parse("a,,c,\n").rows)
        assertEquals(listOf(listOf("", "b")), CsvTable.parse("\"\",b").rows)
    }

    /** A spreadsheet in a language with a decimal comma writes semicolons between fields. */
    @Test fun aSemicolonFileWithDecimalCommasIsReadBySemicolons() {
        val text = "Datum;Paar;Preis;Menge\n01.03.2024;BTCEUR;56123,45;0,015\n02.03.2024;ETHEUR;3012,5;1,25\n"
        val table = CsvTable.parse(text)
        assertEquals(';', table.separator)
        assertEquals(listOf("01.03.2024", "BTCEUR", "56123,45", "0,015"), table.rows[1])
    }

    @Test fun aTabFileIsReadByTabs() {
        val table = CsvTable.parse("time\tpair\tvol\n2024-03-01\tXBTUSD\t0,5\n")
        assertEquals('\t', table.separator)
        assertEquals(listOf("2024-03-01", "XBTUSD", "0,5"), table.rows[1])
    }

    /** Some exports write a line or two before the header; the rows after it still choose the separator. */
    @Test fun linesBeforeTheHeaderDoNotChooseTheSeparator() {
        val text = "Transactions, report of your account\n\nTimestamp;Type;Asset;Quantity\n" +
            "2024-03-01T10:00:00Z;Buy;BTC;0,01\n2024-03-02T10:00:00Z;Sell;BTC;0,005\n"
        val table = CsvTable.parse(text)
        assertEquals(';', table.separator)
        assertEquals(listOf("Transactions, report of your account"), table.rows[0])
        assertEquals(listOf("Timestamp", "Type", "Asset", "Quantity"), table.rows[1])
    }

    /** Lines that no separator splits choose nothing, however many of them come before a short table. */
    @Test fun aShortTableAfterALongHeadingIsStillSplit() {
        val text = "Trade history\nAccount: main\nPeriod: 2024\nTime zone: UTC\nPair;Side\nBTCEUR;BUY\n"
        val table = CsvTable.parse(text)
        assertEquals(';', table.separator)
        assertEquals(listOf("BTCEUR", "BUY"), table.rows[5])
    }

    /** Only the first lines choose the separator; all the lines are read by it. */
    @Test fun aLongFileIsReadWhole() {
        val table = CsvTable.parse("Pair;Amount\n" + "BTCEUR;0,5\n".repeat(50))
        assertEquals(';', table.separator)
        assertEquals(51, table.rows.size)
        assertEquals(listOf("BTCEUR", "0,5"), table.rows[50])
    }

    @Test fun aSingleColumnIsReadAsCommaSeparated() {
        val table = CsvTable.parse("txid\nabc\ndef")
        assertEquals(',', table.separator)
        assertEquals(listOf(listOf("txid"), listOf("abc"), listOf("def")), table.rows)
    }

    @Test fun aQuoteLeftOpenSaysWhereItOpened() {
        for (end in listOf("\n", "\r\n", "\r")) {
            val text = listOf("a,b", "\"c", "d\",e", "f,\"g", "h").joinToString(end)
            val error = assertThrows(CsvTable.Malformed::class.java) { CsvTable.parse(text) }
            assertEquals(CsvTable.Problem.OPEN_QUOTE, error.problem)
            assertEquals("lines ending in ${end.map { it.code }}", 4, error.line)
        }
    }

    @Test fun aFileTooLargeIsRefusedBeforeItIsRead() {
        assertEquals(1, CsvTable.parse("a".repeat(CsvTable.MAX_CHARS)).rows.size)
        val error = assertThrows(CsvTable.Malformed::class.java) {
            CsvTable.parse("a".repeat(CsvTable.MAX_CHARS + 1))
        }
        assertEquals(CsvTable.Problem.TOO_LARGE, error.problem)
    }

    @Test fun moreRowsThanKeptAreRefusedRatherThanCutShort() {
        assertEquals(CsvTable.MAX_ROWS, CsvTable.parse("a\n".repeat(CsvTable.MAX_ROWS)).rows.size)
        val error = assertThrows(CsvTable.Malformed::class.java) {
            CsvTable.parse("a\n".repeat(CsvTable.MAX_ROWS + 1))
        }
        assertEquals(CsvTable.Problem.TOO_MANY_ROWS, error.problem)
        assertEquals(CsvTable.MAX_ROWS + 1, error.line)
    }
}
