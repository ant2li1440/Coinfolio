package com.coinfolio.portfolio.data.imports

import com.coinfolio.portfolio.data.imports.FileDates.Order
import com.coinfolio.portfolio.domain.Portfolio
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** Rows of a trades file read as trades, or as the reason each is not one. */
class TradeRowsTest {
    private val names = listOf("Date", "Pair", "Side", "Price", "Quantity", "Total", "Fee", "Fee Currency")
    private val bitcoin = Leg.Coin("bitcoin", "BTC")
    private val ether = Leg.Coin("ethereum", "ETH")

    private fun read(
        vararg rows: List<String>,
        tickers: Tickers = Tickers(emptyList()),
        chosen: Map<String, Leg> = emptyMap(),
        zone: ZoneId = ZoneOffset.UTC,
    ): List<FileRow> = readAll(rows.toList(), tickers, chosen, zone)

    private fun readAll(
        rows: List<List<String>>,
        tickers: Tickers = Tickers(emptyList()),
        chosen: Map<String, Leg> = emptyMap(),
        zone: ZoneId = ZoneOffset.UTC,
    ): List<FileRow> {
        val table = CsvTable(',', rows)
        val columns = requireNotNull(Columns.guess(table))
        return TradeRows(table, columns, tickers, FileNumbers('.'), FileDates(zone), chosen).read()
    }

    private fun trade(row: FileRow): Trade = (row as FileRow.Read).trade

    private fun figures(trade: Trade) = listOf(trade.date, trade.paid, trade.received, trade.fee)

    private fun problems(rows: List<FileRow>) = rows.map { (it as FileRow.Skipped).problem }

    @Test fun aPurchasePaysTheTotalForTheCoinsAndASaleTheCoinsForTheTotal() {
        val rows = read(
            names,
            listOf("2024-03-10 12:00:00", "BTCUSDT", "BUY", "64000", "0.01", "640", "0.64", "USDT"),
            listOf("2024-03-11 09:30:00", "ETH-EUR", "SELL", "3000", "0.5", "1500", "0.0005", "ETH"),
        )
        assertEquals(listOf(1, 2), rows.map { it.line })
        assertEquals(
            listOf("2024-03-10", Amount(Leg.Usd, 640.0), Amount(bitcoin, 0.01), Amount(Leg.Usd, 0.64)),
            figures(trade(rows[0])),
        )
        assertEquals(
            listOf("2024-03-11", Amount(ether, 0.5), Amount(Leg.Money("EUR"), 1500.0), Amount(ether, 0.0005)),
            figures(trade(rows[1])),
        )
    }

    @Test fun theDayIsTheUsersOwn() {
        val row = listOf("2024-03-10 22:00:00", "BTCUSDT", "BUY", "64000", "0.01", "640", "", "")
        val rows = read(names, row, zone = ZoneId.of("Europe/Moscow"))
        assertEquals("2024-03-11", trade(rows.single()).date)
    }

    @Test fun withoutATotalTheQuantityIsAtThePrice() {
        val rows = read(
            listOf("Date", "Pair", "Side", "Price", "Quantity"),
            listOf("2024-03-10", "BTCUSDT", "BUY", "64000.5", "0.03"),
        )
        assertEquals(Amount(Leg.Usd, 1920.015), trade(rows.single()).paid)
        val empty = read(names, listOf("2024-03-10", "BTCUSDT", "SELL", "64000", "0.01", " ", "", ""))
        assertEquals(Amount(Leg.Usd, 640.0), trade(empty.single()).received)
    }

    @Test fun aFeeWithoutItsAssetIsInTheQuote() {
        val rows = read(
            names,
            listOf("2024-03-10", "BTC/EUR", "BUY", "60000", "0.01", "600", "1.2", ""),
            listOf("2024-03-10", "BTC/EUR", "BUY", "60000", "0.01", "600", "0", "BNB"),
            listOf("2024-03-10", "BTC/EUR", "BUY", "60000", "0.01", "600", "", "BNB"),
        )
        assertEquals(Amount(Leg.Money("EUR"), 1.2), trade(rows[0]).fee)
        assertNull(trade(rows[1]).fee)
        assertNull(trade(rows[2]).fee)
    }

    @Test fun aFeeInAThirdCoinIsInThatCoin() {
        val rows = read(names, listOf("2024-03-10", "ETHBTC", "SELL", "0.05", "2", "0.1", "0.001", "BNB"))
        val trade = trade(rows.single())
        assertEquals(Amount(ether, 2.0), trade.paid)
        assertEquals(Amount(bitcoin, 0.1), trade.received)
        assertEquals(Amount(Leg.Coin("binancecoin", "BNB"), 0.001), trade.fee)
    }

    @Test fun theCoinAndItsQuoteInColumnsOfTheirOwn() {
        val rows = read(
            listOf("Timestamp", "Transaction Type", "Asset", "Quantity", "Price Currency", "Subtotal", "Fees"),
            listOf("2024-03-10T12:00:00Z", "Buy", "eth", "0.5", "EUR", "1500", "2"),
        )
        assertEquals(
            listOf("2024-03-10", Amount(Leg.Money("EUR"), 1500.0), Amount(ether, 0.5), Amount(Leg.Money("EUR"), 2.0)),
            figures(trade(rows.single())),
        )
    }

    @Test fun signsAreNotLookedAtAsTheSideSaysWhichWayTheTradeWent() {
        val rows = read(names, listOf("2024-03-10", "BTCUSDT", "SELL", "64000", "-0.01", "-640", "-0.64", "USDT"))
        assertEquals(
            listOf("2024-03-10", Amount(bitcoin, 0.01), Amount(Leg.Usd, 640.0), Amount(Leg.Usd, 0.64)),
            figures(trade(rows.single())),
        )
    }

    @Test fun sidesAreReadInEnglishAndRussian() {
        val sides = listOf("buy", "B", "Bought", "Покупка", "КУПЛЯ", "sell", "s", "SOLD", "продажа", " Sell ")
        val rows = readAll(listOf(names) + sides.map { listOf("2024-03-10", "BTCUSDT", it, "64000", "0.01", "640") })
        val bought = rows.map { trade(it).received.leg == bitcoin }
        assertEquals(listOf(true, true, true, true, true, false, false, false, false, false), bought)
    }

    @Test fun rowsThatAreNotTradesSayWhy() {
        val rows = read(
            names,
            listOf("", "BTCUSDT", "BUY", "64000", "0.01", "640", "", ""),
            listOf("yesterday", "BTCUSDT", "BUY", "64000", "0.01", "640", "", ""),
            listOf("2024-03-10", "BTCUSDT", "Deposit", "", "0.01", "", "", ""),
            listOf("2024-03-10", "BTC-USDT-SWAP", "BUY", "64000", "0.01", "640", "", ""),
            listOf("2024-03-10", "XYZUSDT", "BUY", "1", "10", "10", "", ""),
            listOf("2024-03-10", "BTCUSDT", "BUY", "64000", "0.01 BTC", "640", "", ""),
            listOf("2024-03-10", "BTCUSDT", "BUY", "64000", "0.01", "640", "0.1", "XYZ"),
            listOf("2024-03-10", "BTCUSDT", "BUY"),
        )
        assertEquals(
            listOf(
                RowProblem.Empty(Role.TIME),
                RowProblem.NotADate("yesterday"),
                RowProblem.NotATrade("Deposit"),
                RowProblem.NotAPair("BTC-USDT-SWAP"),
                RowProblem.Unmatched(Ticker.Unknown("XYZ")),
                RowProblem.NotANumber(Role.QUANTITY, "0.01 BTC"),
                RowProblem.Unmatched(Ticker.Unknown("XYZ")),
                RowProblem.Empty(Role.QUANTITY),
            ),
            problems(rows),
        )
        assertEquals((1..8).toList(), rows.map { it.line })
    }

    @Test fun withoutATotalOrAPriceInItsRowARowIsNotATrade() {
        val rows = read(
            listOf("Date", "Pair", "Side", "Quantity", "Total"),
            listOf("2024-03-10", "BTCUSDT", "BUY", "0.01", ""),
        )
        assertEquals(listOf(RowProblem.Empty(Role.TOTAL)), problems(rows))
    }

    @Test fun theUserSaysWhichCoinATickerIs() {
        val pepe = Leg.Coin("pepe", "PEPE")
        val own = Tickers(
            listOf(
                Portfolio.Asset("pepe", "PEPE", "Pepe", "P"),
                Portfolio.Asset("pepe-eth", "pepe", "Pepe on Ethereum", "P"),
            ),
        )
        val row = listOf("2024-03-10", "PEPEUSDT", "BUY", "0.00001", "1000000", "10", "", "")
        val ambiguous = problems(read(names, row, tickers = own)).single()
        val coins = ((ambiguous as RowProblem.Unmatched).ticker as Ticker.Ambiguous).coins
        assertEquals(listOf("pepe", "pepe-eth"), coins.map { it.id })
        assertEquals(pepe, trade(read(names, row, tickers = own, chosen = mapOf("PEPE" to pepe)).single()).received.leg)
        val unknown = listOf("2024-03-10", "XYZUSDT", "BUY", "1", "10", "10", "0.5", "xyz")
        val xyz = Leg.Coin("xyz-token", "XYZ")
        val trade = trade(read(names, unknown, chosen = mapOf("XYZ" to xyz)).single())
        assertEquals(listOf(Amount(xyz, 10.0), Amount(xyz, 0.5)), listOf(trade.received, trade.fee))
        val inItsColumn = read(
            listOf("Timestamp", "Transaction Type", "Asset", "Quantity", "Price Currency", "Subtotal"),
            listOf("2024-03-10", "Sell", "xyz", "10", "usd", "10"),
            chosen = mapOf("XYZ" to xyz),
        )
        assertEquals(Amount(xyz, 10.0), trade(inItsColumn.single()).paid)
    }

    @Test fun onlyRowsUnderTheNamesAreReadAndNotEmptyOnesOrTheNamesRepeated() {
        val row = listOf("2024-03-10", "BTCUSDT", "BUY", "64000", "0.01", "640", "", "")
        val rows = read(listOf("Trade history"), names, listOf("", " "), row, names, listOf(), row)
        assertEquals(listOf(3, 6), rows.map { it.line })
    }

    @Test fun aTradesKeyIsItsNumberAndMarketOrItsCells() {
        val withIds = names + "Trade ID"
        val rows = read(
            withIds,
            listOf("2024-03-10", "BTCUSDT", "BUY", "64000", "0.01", "640", "", "", " 1001 "),
            listOf("2024-03-10", "ETHUSDT", "BUY", "3000", "1", "3000", "", "", "1001"),
            listOf("2024-03-10", "BTCUSDT", " BUY ", "64000", "0.01", "640", "", "", ""),
        )
        assertEquals(
            listOf(
                "1001\u0000BTC\u0000USDT",
                "1001\u0000ETH\u0000USDT",
                "2024-03-10\u0000BTCUSDT\u0000BUY\u000064000\u00000.01\u0000640\u0000\u0000\u0000",
            ),
            rows.map { trade(it).key },
        )
    }

    @Test fun theDecimalMarkIsTheFilesOwn() {
        val semicolons = CsvTable(';', listOf(names, listOf("2024-03-10", "BTCUSDT", "BUY", "64000", "1", "64000")))
        val columns = requireNotNull(Columns.guess(semicolons))
        assertEquals(',', TradeRows.markOf(semicolons, columns))
        val commas = CsvTable(',', semicolons.rows)
        assertEquals('.', TradeRows.markOf(commas, columns))
        val written = CsvTable(';', listOf(names, listOf("2024-03-10", "BTCUSDT", "BUY", "64 000,5", "0,01", "")))
        assertEquals(',', TradeRows.markOf(written, columns))
        val rows = TradeRows(written, columns, Tickers(emptyList()), FileNumbers(','), FileDates(ZoneOffset.UTC)).read()
        assertEquals(Amount(Leg.Usd, 640.005), trade(rows.single()).paid)
        val disagree = CsvTable(',', listOf(names, listOf("", "", "", "1.5", "0,25", "")))
        assertNull(TradeRows.markOf(disagree, columns))
        val either = CsvTable(';', listOf(names, listOf("2024-03-10", "BTCUSDT", "BUY", "64000", "1,234", "")))
        assertNull(TradeRows.markOf(either, columns))
    }

    @Test fun theOrderOfDayAndMonthIsTheFilesOwn() {
        fun orderOf(vararg dates: String): Order? {
            val table = CsvTable(',', listOf(names) + dates.map { listOf(it, "BTCUSDT") })
            return TradeRows.orderOf(table, requireNotNull(Columns.guess(table)))
        }
        assertEquals(Order.DAY_FIRST, orderOf("10/03/2024", "25/03/2024"))
        assertEquals(Order.MONTH_FIRST, orderOf("03/10/2024", "03/25/2024 14:00"))
        assertEquals(Order.DAY_FIRST, orderOf("10/10/2024"))
        assertNull(orderOf("10/03/2024"))
        assertNull(orderOf("25/03/2024", "03/25/2024"))
    }

    /** What the user is shown when asked: the first number and date the answer changes, as the file writes them. */
    @Test fun theNumberAndDateToAskAboutAreTheFirstTheAnswerChanges() {
        fun table(vararg rows: List<String>) = CsvTable(',', listOf(names) + rows.toList())
        val columns = requireNotNull(Columns.guess(table()))
        val either = table(
            listOf("2024-03-10", "BTCUSDT", "BUY", "64000", "12", "1 000", "0"),
            listOf("05/05/2024", "BTCUSDT", "BUY", "64000", "1", "", " 1,234 "),
            listOf("03/04/2024", "BTCUSDT", "BUY", "1.5", "1", "", ""),
        )
        assertEquals("1,234", TradeRows.twoWayNumber(either, columns))
        assertEquals("03/04/2024", TradeRows.twoWayDate(either, columns))
        val oneWay = table(listOf("13/04/2024", "BTCUSDT", "BUY", "64000", "0,5", "", ""))
        assertEquals("0,5", TradeRows.twoWayNumber(oneWay, columns))
        assertEquals("13/04/2024", TradeRows.twoWayDate(oneWay, columns))
        val plain = table(listOf("05/05/2024", "BTCUSDT", "BUY", "64000", "1 000", "", "2024-03-10"))
        assertNull(TradeRows.twoWayNumber(plain, columns))
        assertNull(TradeRows.twoWayDate(plain, columns))
    }

    /**
     * A file naming no column, with the columns the user said: every row is read, the first one too, and its numbers
     * and dates tell their mark and order.
     */
    @Test fun aFileNamingNoColumnHasATradeInEveryRow() {
        val table = CsvTable(
            ',',
            listOf(
                listOf("25/03/2024 12:00", "ETHUSDT", "BUY", "3000", "0,5"),
                listOf("10/04/2024 09:30", "ETHUSDT", "SELL", "3200", "1"),
            ),
        )
        val roles = mapOf(Role.TIME to 0, Role.PAIR to 1, Role.SIDE to 2, Role.PRICE to 3, Role.QUANTITY to 4)
        val columns = Columns(Columns.NONE, roles)
        assertEquals(',', TradeRows.markOf(table, columns))
        assertEquals(Order.DAY_FIRST, TradeRows.orderOf(table, columns))
        val dates = FileDates(ZoneOffset.UTC, Order.DAY_FIRST)
        val rows = TradeRows(table, columns, Tickers(emptyList()), FileNumbers(','), dates).read()
        assertEquals(listOf(0, 1), rows.map { it.line })
        assertEquals(
            listOf("2024-03-25", Amount(Leg.Usd, 1500.0), Amount(ether, 0.5)),
            figures(trade(rows[0])).take(3),
        )
        assertEquals(
            listOf("2024-04-10", Amount(ether, 1.0), Amount(Leg.Usd, 3200.0)),
            figures(trade(rows[1])).take(3),
        )
    }

    /** A role no column holds is what the user said for every row: the side, the quote (a fee without an asset too). */
    @Test fun aRoleNoColumnHoldsIsWhatTheUserSaidForEveryRow() {
        val table = CsvTable(
            ',',
            listOf(
                listOf("Date", "Coin", "Price", "Quantity", "Fee"),
                listOf("2024-03-10 12:00:00", "BTC", "60000", "0.01", "6"),
                listOf("2024-03-11 09:30:00", "eth", "3000", "0.5", ""),
            ),
        )
        val guessed = requireNotNull(Columns.guess(table))
        assertEquals(listOf(Role.QUOTE, Role.SIDE), guessed.missing())
        val euro = Leg.Money("EUR")
        val sold = guessed.fixing(Role.QUOTE, "eur").fixing(Role.SIDE, TradeRows.SELL)
        val sales = TradeRows(table, sold, Tickers(emptyList()), FileNumbers('.'), FileDates(ZoneOffset.UTC)).read()
        assertEquals(
            listOf("2024-03-10", Amount(bitcoin, 0.01), Amount(euro, 600.0), Amount(euro, 6.0)),
            figures(trade(sales[0])),
        )
        assertEquals(listOf("2024-03-11", Amount(ether, 0.5), Amount(euro, 1500.0), null), figures(trade(sales[1])))
        val bought = guessed.fixing(Role.QUOTE, "USD").fixing(Role.SIDE, TradeRows.BUY)
        val buys = TradeRows(table, bought, Tickers(emptyList()), FileNumbers('.'), FileDates(ZoneOffset.UTC)).read()
        assertEquals(
            listOf("2024-03-10", Amount(Leg.Usd, 600.0), Amount(bitcoin, 0.01), Amount(Leg.Usd, 6.0)),
            figures(trade(buys[0])),
        )
    }

    @Test fun columnsMissingForTradesAreNotRead() {
        val table = CsvTable(',', listOf(listOf("Date", "Pair", "Side")))
        val columns = requireNotNull(Columns.guess(table))
        assertThrows(IllegalArgumentException::class.java) {
            TradeRows(table, columns, Tickers(emptyList()), FileNumbers('.'), FileDates(ZoneOffset.UTC))
        }
    }
}
