package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.imports.Columns
import com.coinfolio.portfolio.data.imports.CsvTable
import com.coinfolio.portfolio.data.imports.FileDates.Order
import com.coinfolio.portfolio.data.imports.ImportPlan
import com.coinfolio.portfolio.data.imports.LeftOut
import com.coinfolio.portfolio.data.imports.Leg
import com.coinfolio.portfolio.data.imports.Role
import com.coinfolio.portfolio.data.imports.RowProblem
import com.coinfolio.portfolio.data.imports.Ticker
import com.coinfolio.portfolio.data.imports.TradeFile
import com.coinfolio.portfolio.domain.Portfolio
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A trades file is shown before anything is written: what it adds, and the rows it leaves out by reason and line. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TradePreviewTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val preview = TradePreview(context)

    @Before fun inRussian() = AppLanguage.use(false)

    @After fun russian() = AppLanguage.use(false)

    private val bitcoin = Portfolio.Purchase("t1", "bitcoin", 0.01, 60000.0, "2024-03-10", 600.6)
    private val sale = Portfolio.BalanceOperation.sale("t2", "ethereum", 1.0, 3000.0, 2997.0, "2024-03-10", "")
    private val xyz = Portfolio.Asset("xyz-token", "XYZ", "XYZ", "X")

    /** A table whose rows 0..12 are on lines 1, 2, 4, 5, …: a blank line after the second. */
    private val table = CsvTable(',', List(13) { listOf("row $it") }, List(13) { if (it < 2) it + 1 else it + 2 })

    private fun planned(
        purchases: List<Portfolio.Purchase> = emptyList(),
        operations: List<Portfolio.BalanceOperation> = emptyList(),
        assets: List<Portfolio.Asset> = emptyList(),
        leftOut: List<LeftOut> = emptyList(),
        problems: Map<Leg, String> = emptyMap(),
    ) = TradeFile.Planned(ImportPlan(purchases, operations, assets, leftOut), problems, table, Columns.UNNAMED)

    /** Every reason a row is left out for, the rows already in the portfolio and a price whose source said why. */
    private val mixed = planned(
        purchases = listOf(bitcoin, bitcoin),
        operations = listOf(sale),
        assets = listOf(xyz),
        leftOut = listOf(
            LeftOut.Known(2),
            LeftOut.NotATrade(3, RowProblem.Unmatched(Ticker.Unknown("ABC"))),
            LeftOut.NotATrade(4, RowProblem.NotATrade("DEPOSIT")),
            LeftOut.Unpriced(5, Leg.Money("EUR"), "2024-03-10"),
            LeftOut.NotATrade(6, RowProblem.Unmatched(Ticker.Unknown("ABC"))),
            LeftOut.NotATrade(7, RowProblem.NotANumber(Role.PRICE, "abc")),
            LeftOut.NotATrade(8, RowProblem.Empty(Role.QUANTITY)),
            LeftOut.NotATrade(9, RowProblem.NotADate("yesterday")),
            LeftOut.NotATrade(10, RowProblem.NotAPair("BTC")),
            LeftOut.Unpriced(11, Leg.Coin("xyz-token", "XYZ"), "2024-03-11"),
            LeftOut.Invalid(12, null),
            LeftOut.NoCoin(1),
            LeftOut.Known(0),
        ),
        problems = mapOf(Leg.Money("EUR") to "Frankfurter не отвечает"),
    )

    @Test fun aFileSaysWhatItAddsAndWhichLinesItLeavesOutAndWhy() {
        assertFalse(preview.addsNothing(mixed))
        assertEquals("Импортировать сделки?", preview.title(mixed))
        assertEquals(
            """
            Покупок: 2. Продаж: 1.
            Новые монеты: XYZ.
            Уже есть в портфеле — строк: 2.

            Пропущено:
            • Монета ABC не найдена — строки 5, 8
            • Не покупка и не продажа (ввод, вывод, награда) — строка 6
            • Нет цены EUR в долларах (Frankfurter не отвечает) — строка 7
            • Не удалось прочитать — строки 9, 10, 11, 12
            • Нет цены XYZ в долларах — строка 13
            • Не похоже на сделку — строка 14
            • Без монеты: валюта на доллары или стейблкоин на стейблкоин — строка 2

            Записи из файла добавятся в портфель; то, что в нём уже есть, не изменится.
            """.trimIndent(),
            preview.message(mixed),
        )
    }

    @Test fun inEnglishTheFileIsSaidInEnglish() {
        AppLanguage.use(true)
        assertEquals("Import the trades?", preview.title(mixed))
        assertEquals(
            """
            Purchases: 2. Sales: 1.
            New coins: XYZ.
            Already in the portfolio — rows: 2.

            Left out:
            • Coin ABC is not found — lines 5, 8
            • Not a purchase or a sale (a deposit, a withdrawal, a reward) — line 6
            • No price of EUR in dollars (Frankfurter не отвечает) — line 7
            • Could not be read — lines 9, 10, 11, 12
            • No price of XYZ in dollars — line 13
            • Does not look like a trade — line 14
            • No coin: a currency for dollars or one stablecoin for another — line 2

            The records from the file are added to the portfolio; what it already has does not change.
            """.trimIndent(),
            preview.message(mixed),
        )
    }

    /** A file read before adds nothing: only what the portfolio has already, and no word of adding. */
    @Test fun aFileThatAddsNothingSaysSo() {
        val again = planned(leftOut = listOf(LeftOut.Known(2), LeftOut.Known(3)))
        assertTrue(preview.addsNothing(again))
        assertEquals("Добавлять нечего", preview.title(again))
        assertEquals("Уже есть в портфеле — строк: 2.", preview.message(again))
        val sold = planned(operations = listOf(sale))
        assertFalse(preview.addsNothing(sold))
        assertEquals("Импортировать сделки?", preview.title(sold))
    }

    /** A file read with the columns the user said for a file named the same says so last, in either language. */
    @Test fun aFileReadWithTheColumnsKeptSaysSo() {
        val recalled = planned(purchases = listOf(bitcoin)).copy(recalled = true)
        assertEquals(
            "Покупок: 1. Продаж: 0.\n\n" +
                "Записи из файла добавятся в портфель; то, что в нём уже есть, не изменится.\n\n" +
                "Колонки прочитаны так, как вы указали при прошлом импорте файла с такими же названиями колонок; " +
                "проверить их можно кнопкой «Колонки».",
            preview.message(recalled),
        )
        val nothing = planned().copy(recalled = true)
        assertEquals(
            "Колонки прочитаны так, как вы указали при прошлом импорте файла с такими же названиями колонок; " +
                "проверить их можно кнопкой «Колонки».",
            preview.message(nothing),
        )
        AppLanguage.use(true)
        assertTrue(
            preview.message(recalled).endsWith(
                "\n\nThe columns are read as you said when you last imported a file with the same column names; " +
                    "you can check them with “Columns”.",
            ),
        )
    }

    /**
     * A coin under a symbol the user keeps for several, and a record the app refuses, say which and why; with nothing
     * said before them the rows left out come first.
     */
    @Test fun anAmbiguousCoinAndARefusedRecordSayWhich() {
        val file = planned(
            leftOut = listOf(
                LeftOut.NotATrade(2, RowProblem.Unmatched(Ticker.Ambiguous("ETH", emptyList()))),
                LeftOut.Invalid(3, "Недостаточно BTC"),
            ),
        )
        assertEquals(
            """
            Пропущено:
            • Под ETH у вас несколько монет — строка 4
            • Не похоже на сделку (Недостаточно BTC) — строка 5
            """.trimIndent(),
            preview.message(file),
        )
    }

    /** Past ten lines of a reason, the rest are counted. */
    @Test fun aLongListOfLinesIsCutShort() {
        val unreadable = (0 until 13).map { LeftOut.NotATrade(it, RowProblem.NotADate("—")) }
        assertEquals(
            "• Не удалось прочитать — строки 1, 2, 4, 5, 6, 7, 8, 9, 10, 11 и ещё 3",
            preview.message(planned(leftOut = unreadable)).lines().last(),
        )
        val ten = unreadable.take(TradePreview.MAX_LINES)
        assertEquals(
            "• Не удалось прочитать — строки 1, 2, 4, 5, 6, 7, 8, 9, 10, 11",
            preview.message(planned(leftOut = ten)).lines().last(),
        )
    }

    @Test fun aFileThatCannotBeReadSaysWhy() {
        assertEquals(
            "Файл слишком большой: больше 10 миллионов знаков",
            preview.problem(TradeFile.NotATable(CsvTable.Problem.TOO_LARGE, 0)),
        )
        assertEquals(
            "В файле больше 100 000 строк",
            preview.problem(TradeFile.NotATable(CsvTable.Problem.TOO_MANY_ROWS, 100_001)),
        )
        assertEquals(
            "Кавычка в строке 4 не закрыта",
            preview.problem(TradeFile.NotATable(CsvTable.Problem.OPEN_QUOTE, 4)),
        )
        val noHeader = preview.problem(TradeFile.NoColumns(table, null))
        assertEquals("В файле нет строки с названиями колонок сделок", noHeader)
        val some = Columns(0, mapOf(Role.TIME to 0, Role.BASE to 1))
        assertEquals(
            "В файле нет колонок: валюта сделки, покупка или продажа, количество, цена",
            preview.problem(TradeFile.NoColumns(table, some)),
        )
        val columns = Columns(0, mapOf(Role.TIME to 0, Role.PAIR to 1, Role.SIDE to 2, Role.QUANTITY to 3))
        val mark = "По числам файла не понять, что отделяет в них дробную часть — точка или запятая."
        val order = "Даты в файле не дают понять, где день, а где месяц."
        assertEquals(mark, preview.problem(TradeFile.Unclear(table, columns, null, Order.DAY_FIRST)))
        assertEquals(order, preview.problem(TradeFile.Unclear(table, columns, '.', null)))
        assertEquals("$mark $order", preview.problem(TradeFile.Unclear(table, columns, null, null)))
        assertNull(preview.problem(mixed))
    }

    @Test fun inEnglishAFileThatCannotBeReadSaysWhyInEnglish() {
        AppLanguage.use(true)
        assertEquals(
            "The quote on line 4 is not closed",
            preview.problem(TradeFile.NotATable(CsvTable.Problem.OPEN_QUOTE, 4)),
        )
        assertEquals(
            "The file lacks columns: date and time, pair (such as BTCUSDT), buy or sell, quantity, price",
            preview.problem(TradeFile.NoColumns(table, Columns(0, emptyMap()))),
        )
        val columns = Columns(0, mapOf(Role.TIME to 0, Role.PAIR to 1, Role.SIDE to 2, Role.QUANTITY to 3))
        assertEquals(
            "The file's numbers do not tell whether a point or a comma separates the fraction. " +
                "Dates in the file do not tell which is the day and which the month.",
            preview.problem(TradeFile.Unclear(table, columns, null, null)),
        )
    }

    /** Each role a column can hold has its name, in both languages. */
    @Test fun everyRoleOfAColumnHasItsName() {
        val russian = listOf(
            "дата и время", "пара (например, BTCUSDT)", "монета", "валюта сделки", "покупка или продажа",
            "количество", "цена", "сумма", "комиссия", "валюта комиссии", "номер сделки",
        )
        assertEquals(russian, Role.entries.map(preview::role))
        AppLanguage.use(true)
        val english = listOf(
            "date and time", "pair (such as BTCUSDT)", "coin", "currency of the trade", "buy or sell",
            "quantity", "price", "total", "fee", "currency of the fee", "trade number",
        )
        assertEquals(english, Role.entries.map(preview::role))
    }
}
