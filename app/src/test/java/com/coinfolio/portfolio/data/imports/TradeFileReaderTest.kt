package com.coinfolio.portfolio.data.imports

import com.coinfolio.portfolio.data.FxHistory
import com.coinfolio.portfolio.data.imports.FileDates.Order
import com.coinfolio.portfolio.domain.Portfolio
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A trades file read into what it would add, from its text to the records; prices come from fakes. */
class TradeFileReaderTest {
    private val empty = Ledger(emptySet(), emptySet(), emptySet())

    /** One euro is two dollars on 2024-03-10; a currency source that fails says why. */
    private val euros = FxHistory.Source { _, _, _ -> mapOf(LocalDate.parse("2024-03-10") to 0.5) }
    private val noEuros = FxHistory.Source { _, _, _ -> throw IOException("Frankfurter не отвечает") }

    private fun reader(
        currencies: FxHistory.Source = euros,
        zone: ZoneId = ZoneOffset.UTC,
        recall: (CsvTable) -> Columns? = { null },
    ) = TradeFileReader(
        ImportPrices(currencies, { emptyList() }, { LocalDate.parse("2024-03-12") }, Dispatchers.Unconfined),
        zone,
        "из файла",
        recall,
        Dispatchers.Unconfined,
    )

    private fun read(
        text: String,
        reader: TradeFileReader = reader(),
        own: List<Portfolio.Asset> = emptyList(),
        ledger: Ledger = empty,
        choices: FileChoices = FileChoices(),
    ) = runBlocking { reader.read(text, own, ledger, choices) }

    private fun planned(file: TradeFile): TradeFile.Planned {
        assertTrue("$file", file is TradeFile.Planned)
        return file as TradeFile.Planned
    }

    private val trades = """
        Exported 2024-03-12
        Date(UTC),Pair,Side,Price,Executed,Total,Fee,Fee Asset,Trade ID
        2024-03-10 14:05:09,BTCUSDT,BUY,60000,0.01,600,0.6,USDT,1
        2024-03-10 15:00:00,ETHUSDT,SELL,3000,1,3000,3,USDT,2
        2024-03-10 16:00:00,BTCEUR,BUY,50000,0.02,1000,,,3
    """.trimIndent()

    @Test fun aFileOfTradesBecomesTheRecordsThePortfolioLacks() {
        val file = planned(read(trades))
        assertEquals(
            listOf(Triple("bitcoin", "2024-03-10", 600.6), Triple("bitcoin", "2024-03-10", 2000.0)),
            file.plan.purchases.map { Triple(it.coin, it.date, it.invested) },
        )
        assertEquals(
            listOf(listOf<Any>("ethereum", -1.0, 2997.0, "из файла")),
            file.plan.operations.map { listOf(it.coin, it.quantity, it.proceeds, it.note) },
        )
        assertEquals(emptyList<LeftOut>(), file.plan.leftOut)
        assertEquals(emptyList<Portfolio.Asset>(), file.plan.assets)
        assertEquals(emptyMap<Leg, String>(), file.problems)
    }

    @Test fun theSameFileReadAgainAddsNothing() {
        val first = planned(read(trades)).plan
        val ledger = Ledger(first.purchases.map { it.id }.toSet(), first.operations.map { it.id }.toSet(), emptySet())
        val again = planned(read(trades, ledger = ledger)).plan
        assertEquals(0, again.purchases.size + again.operations.size)
        assertEquals(listOf(LeftOut.Known(2), LeftOut.Known(3), LeftOut.Known(4)), again.leftOut)
    }

    /** Rows left out are told by the line of the file they are on, past lines with nothing in them. */
    @Test fun rowsLeftOutAreToldByTheLineOfTheFileTheyAreOn() {
        val text = listOf(
            "Exported 2024-03-12",
            "",
            "Date(UTC),Pair,Side,Price,Executed,Total,Fee,Fee Asset,Trade ID",
            "2024-03-10 14:05:09,BTCUSDT,BUY,60000,0.01,600,0.6,USDT,1",
            "",
            "2024-03-10 16:00:00,XYZUSDT,BUY,1,3,3,,,2",
        ).joinToString("\n")
        val file = planned(read(text))
        assertEquals(listOf(6), file.plan.leftOut.map(file::lineOf))
        val ledger = Ledger(file.plan.purchases.map { it.id }.toSet(), emptySet(), emptySet())
        val again = planned(read(text, ledger = ledger))
        assertEquals(listOf(4, 6), again.plan.leftOut.map(again::lineOf))
    }

    @Test fun daysAreTheUsersAndPricesNotFoundSayWhy() {
        val late = "Time,Pair,Side,Price,Quantity\n2024-03-09 22:30:00,BTCEUR,BUY,50000,0.02"
        val file = planned(read(late, reader(noEuros, ZoneId.of("Europe/Moscow"))))
        assertEquals(listOf(LeftOut.Unpriced(1, Leg.Money("EUR"), "2024-03-10")), file.plan.leftOut)
        assertEquals(mapOf(Leg.Money("EUR") to "Frankfurter не отвечает"), file.problems)
    }

    @Test fun textThatIsNotATableSaysWhereItBreaks() {
        assertEquals(
            TradeFile.NotATable(CsvTable.Problem.OPEN_QUOTE, 2),
            read("Time,Pair,Side,Price,Quantity\n2024-03-10,\"BTCUSDT,BUY,1,1"),
        )
    }

    @Test fun aFileWithoutTheColumnsOfTradesSaysWhichAreMissing() {
        val notes = read("hello,world\n1,2")
        assertEquals(null, (notes as TradeFile.NoColumns).columns)
        val partial = read("Time,Pair,Side\n2024-03-10,BTCUSDT,BUY")
        assertEquals(listOf(Role.QUANTITY, Role.PRICE), (partial as TradeFile.NoColumns).columns?.missing())
    }

    @Test fun numbersOrDatesThatDisagreeAreLeftToTheUser() {
        val text = "Time;Pair;Side;Price;Quantity\n13/03/2024;BTCUSDT;BUY;1.5;1\n03/14/2024;BTCUSDT;BUY;1,5;1"
        val file = read(text)
        assertTrue("$file", file is TradeFile.Unclear)
        assertEquals(listOf<Any?>(null, null), (file as TradeFile.Unclear).let { listOf(it.mark, it.order) })
    }

    @Test fun numbersOrDatesThatCanBeReadEitherWayAreLeftToTheUser() {
        val text = "Time;Pair;Side;Price;Quantity\n10/03/2024;BTCUSDT;BUY;1,234;1"
        val file = read(text)
        assertTrue("$file", file is TradeFile.Unclear)
        assertEquals(listOf<Any?>(null, null), (file as TradeFile.Unclear).let { listOf(it.mark, it.order) })
    }

    @Test fun theOrderAndCoinsTheUserSaidAreTaken() {
        val text = "Time;Pair;Side;Price;Quantity\n10/03/2024;BTCUSDT;BUY;1,5;1\n03/11/2024;XYZUSDT;BUY;1,5;2"
        val unclear = read(text)
        assertEquals(listOf<Any?>(',', null), (unclear as TradeFile.Unclear).let { listOf(it.mark, it.order) })
        val own = planned(read(text, choices = FileChoices(order = Order.DAY_FIRST)))
        assertEquals(listOf("2024-03-10"), own.plan.purchases.map { it.date })
        assertEquals(listOf(LeftOut.NotATrade(2, RowProblem.Unmatched(Ticker.Unknown("XYZ")))), own.plan.leftOut)
        val xyz = Leg.Coin("xyz-token", "XYZ")
        val choices = FileChoices(order = Order.MONTH_FIRST, coins = mapOf("XYZ" to xyz))
        val file = planned(read(text, choices = choices))
        assertEquals(
            listOf(Triple("bitcoin", "2024-10-03", 1.5), Triple("xyz-token", "2024-03-11", 3.0)),
            file.plan.purchases.map { Triple(it.coin, it.date, it.invested) },
        )
        assertEquals(listOf("xyz-token"), file.plan.assets.map { it.id })
    }

    @Test fun theMarkAndColumnsTheUserSaidAreTaken() {
        val text = "Time,Pair,Side,Price,Quantity\n2024-03-10,BTCUSDT,BUY,\"1,234\",1"
        assertEquals(null, (read(text) as TradeFile.Unclear).mark)
        assertEquals(
            listOf(1234.0),
            planned(read(text, choices = FileChoices(mark = '.'))).plan.purchases.map { it.invested },
        )
        assertEquals(
            listOf(1.234),
            planned(read(text, choices = FileChoices(mark = ','))).plan.purchases.map { it.invested },
        )
        val roles = mapOf(Role.TIME to 0, Role.PAIR to 1, Role.SIDE to 2, Role.PRICE to 3, Role.QUANTITY to 4)
        val unnamed = "When,Market,Way,At,How many\n2024-03-10,BTCUSDT,BUY,60000,0.01"
        assertTrue(read(unnamed) is TradeFile.NoColumns)
        val file = planned(read(unnamed, choices = FileChoices(Columns(0, roles))))
        assertEquals(listOf("bitcoin"), file.plan.purchases.map { it.coin })
    }

    /** What a file adds carries its table and the columns it was read with, guessed or said, to be corrected. */
    @Test fun whatAFileAddsCarriesTheColumnsItWasReadWith() {
        val file = planned(read(trades))
        val roles = mapOf(
            Role.TIME to 0, Role.PAIR to 1, Role.SIDE to 2, Role.PRICE to 3, Role.QUANTITY to 4, Role.TOTAL to 5,
            Role.FEE to 6, Role.FEE_ASSET to 7, Role.ID to 8,
        )
        assertEquals(Columns(1, roles), file.columns)
        assertEquals(listOf("Exported 2024-03-12"), file.table.rows.first())
        assertEquals(5, file.table.rows.size)
        val said = Columns(1, roles - Role.FEE)
        val corrected = planned(read(trades, choices = FileChoices(said)))
        assertEquals(said, corrected.columns)
        assertEquals(listOf(600.0, 2000.0), corrected.plan.purchases.map { it.invested })
    }

    /**
     * The columns kept for a file named the same (ColumnMemory) are read with over the app's guess, and said to be;
     * what the user says now is taken over them, without asking what is kept.
     */
    @Test fun theColumnsKeptForAFileNamedTheSameAreReadWith() {
        val roles = mapOf(
            Role.TIME to 0, Role.PAIR to 1, Role.SIDE to 2, Role.PRICE to 3, Role.QUANTITY to 4, Role.TOTAL to 5,
            Role.FEE to 6, Role.FEE_ASSET to 7, Role.ID to 8,
        )
        val asked = mutableListOf<CsvTable>()
        val kept = Columns(1, roles - Role.FEE)
        val reader = reader(recall = { table -> kept.also { asked += table } })
        val file = planned(read(trades, reader))
        assertEquals(listOf(listOf("Exported 2024-03-12")), asked.map { it.rows.first() })
        assertEquals(kept, file.columns)
        assertTrue(file.recalled)
        assertEquals(listOf(600.0, 2000.0), file.plan.purchases.map { it.invested })
        val said = Columns(1, roles)
        val corrected = planned(read(trades, reader, choices = FileChoices(said)))
        assertEquals(said, corrected.columns)
        assertEquals(false, corrected.recalled)
        assertEquals(1, asked.size)
        // Nothing kept: the app's own guess, not said to be kept.
        val guessed = planned(read(trades))
        assertEquals(Columns(1, roles), guessed.columns)
        assertEquals(false, guessed.recalled)
    }

    /** A file naming no column, read with the columns the user said: its first row is a trade too. */
    @Test fun aFileNamingNoColumnIsReadWithTheColumnsTheUserSaid() {
        val text = "2024-03-10 14:05:09,ETHUSDT,BUY,3000,0.5\n2024-03-10 15:00:00,ETHUSDT,BUY,3000,0.25"
        assertEquals(null, (read(text) as TradeFile.NoColumns).columns)
        val roles = mapOf(Role.TIME to 0, Role.PAIR to 1, Role.SIDE to 2, Role.PRICE to 3, Role.QUANTITY to 4)
        val file = planned(read(text, choices = FileChoices(Columns(Columns.NONE, roles))))
        assertEquals(listOf(1500.0, 750.0), file.plan.purchases.map { it.invested })
        assertEquals(emptyList<LeftOut>(), file.plan.leftOut)
    }

    /** What the user is asked about: each ticker whose coin is not known, or is one of several kept, once. */
    @Test fun theTickersWhoseCoinTheUserSaysAreListedOnceInFileOrder() {
        val own = listOf(
            Portfolio.Asset("pepe", "PEPE", "Pepe", "P"),
            Portfolio.Asset("pepe-eth", "pepe", "Pepe on Ethereum", "P"),
        )
        val text = """
            Date(UTC),Pair,Side,Price,Executed,Total,Fee,Fee Asset,Trade ID
            2024-03-10 14:05:09,XYZUSDT,BUY,1,10,10,,,1
            2024-03-10 15:00:00,PEPEUSDT,BUY,0.00001,1000000,10,,,2
            2024-03-10 16:00:00,XYZUSDT,BUY,1,5,5,,,3
            2024-03-10 17:00:00,BTCUSDT,BUY,60000,0.01,600,,,4
        """.trimIndent()
        val pepe = Ticker.Ambiguous("PEPE", listOf(Leg.Coin("pepe", "PEPE"), Leg.Coin("pepe-eth", "PEPE")))
        assertEquals(listOf(Ticker.Unknown("XYZ"), pepe), planned(read(text, own = own)).unmatched())
        val xyz = FileChoices(coins = mapOf("XYZ" to Leg.Coin("xyz-token", "XYZ")))
        assertEquals(listOf(pepe), planned(read(text, own = own, choices = xyz)).unmatched())
        assertEquals(emptyList<Ticker>(), planned(read(trades)).unmatched())
    }

    @Test fun aCoinTheUserFoundIsAddedUnderTheNameFound() {
        val text = "Time,Pair,Side,Price,Quantity\n2024-03-10,XYZUSDT,BUY,2,100"
        val choices = FileChoices(
            coins = mapOf("XYZ" to Leg.Coin("xyz-token", "XYZ")),
            names = mapOf("xyz-token" to "XYZ Token"),
        )
        val file = planned(read(text, choices = choices))
        assertEquals(listOf("xyz-token"), file.plan.purchases.map { it.coin })
        assertEquals(
            listOf(listOf("xyz-token", "XYZ", "XYZ Token")),
            file.plan.assets.map { listOf(it.id, it.symbol, it.name) },
        )
    }

    @Test fun theCoinsTheUserKeepsNameTheTickers() {
        val mine = Portfolio.Asset("my-btc", "BTC", "My bitcoin", "B")
        val text = "Time,Pair,Side,Price,Quantity\n2024-03-10,BTCUSDT,BUY,60000,0.01"
        val file = planned(read(text, own = listOf(mine)))
        assertEquals(listOf("my-btc"), file.plan.purchases.map { it.coin })
        assertEquals(emptyList<Portfolio.Asset>(), file.plan.assets)
    }
}
