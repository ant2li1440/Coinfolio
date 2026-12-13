package com.coinfolio.portfolio

import android.app.Dialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/**
 * A trades file with no row naming columns the app knows, read inside the app: which row names its columns, or that
 * none does, is asked first, then which column holds each thing its rows need.
 */
class TradeColumnFlowTest : TradeFlowTest() {
    /** A purchase of bitcoin, in a row that names no column. */
    private val bitcoinRow = "2024-03-10 14:05:09,BTCUSDT,BUY,60000,0.01"

    /** The answers [picks], one to each question from [first] on; the window shown after the last. */
    private fun answered(first: Dialog, vararg picks: Int): Dialog = picks.fold(first) { asked, pick ->
        UiDialogs.choose(asked, pick)
        next(asked)
    }

    /**
     * The row the user says names the columns: a name known in it is taken, the others are offered for what the rows
     * still need, and the file is read once after the last answer.
     */
    @Test fun theRowTheUserSaysNamesTheColumnsAndTheirNamesAreOffered() {
        read(file("Exportiert 2024-03-12,,,,\nDate,Markt,Richtung,Kurs,Menge\n$bitcoinRow\n"))
        val names = next(null)
        assertEquals(
            "В файле не нашлось строки с названиями колонок, которые знает приложение. Какая строка — названия?",
            UiDialogs.title(names),
        )
        assertEquals(
            listOf(
                "Строка 1: Exportiert 2024-03-12",
                "Строка 2: Date, Markt, Richtung, Kurs, Menge",
                "Строка 3: 2024-03-10 14:05:09, BTCUSDT, BUY, 60000, 0.01",
                "Названий нет — выбрать колонки по номерам",
            ),
            UiDialogs.items(names),
        )
        assertEquals("Отмена", UiDialogs.negative(names).text)
        val toasts = ShadowToast.shownToastCount()
        UiDialogs.choose(names, 1)
        // Date is a name the app knows: the time is not asked for.
        val market = next(names)
        assertEquals("Какая колонка файла — это пара (например, BTCUSDT) или монета?", UiDialogs.title(market))
        assertEquals(
            listOf("Markt: BTCUSDT", "Richtung: BUY", "Kurs: 60000", "Menge: 0.01"),
            UiDialogs.items(market),
        )
        // Markt, a pair; Richtung; Menge for the quantity; Kurs, the price of one coin.
        val price = answered(market, 0, 0, 0, 1, 0)
        assertEquals("Что в колонке «Kurs»?", UiDialogs.title(price))
        assertEquals("Not read again before the last answer", toasts, ShadowToast.shownToastCount())
        UiDialogs.choose(price, 0)
        val question = next(price)
        assertEquals("Read again once, after the last answer", toasts + 1, ShadowToast.shownToastCount())
        val bought = purchasesOnYes(question).single()
        assertEquals(listOf<Any>("bitcoin", "2024-03-10", 0.01, 60_000.0), bought.let {
            listOf(it.coin, it.date, it.quantity, it.price)
        })
    }

    /** A file naming no column: each column is called by its number, and its first row is a trade too. */
    @Test fun aFileNamingNoColumnIsReadByTheNumbersOfItsColumnsFromItsFirstRow() {
        read(file("2024-03-10 14:05:09,BTCUSDT,BUY,60000,0.01\n2024-03-11 09:00:00,ETHUSDT,BUY,3000,0.5\n"))
        val names = next(null)
        assertEquals(
            listOf(
                "Строка 1: 2024-03-10 14:05:09, BTCUSDT, BUY, 60000, 0.01",
                "Строка 2: 2024-03-11 09:00:00, ETHUSDT, BUY, 3000, 0.5",
                "Названий нет — выбрать колонки по номерам",
            ),
            UiDialogs.items(names),
        )
        UiDialogs.choose(names, 2)
        val time = next(names)
        assertEquals(
            listOf("Колонка 1: 2024-03-10 14:05:09", "Колонка 2: BTCUSDT", "Колонка 3: BUY", "Колонка 4: 60000",
                "Колонка 5: 0.01"),
            UiDialogs.items(time),
        )
        val question = answered(time, 0, 0, 0, 0, 1, 0, 0)
        assertEquals(
            listOf(Triple("bitcoin", "2024-03-10", 0.01), Triple("ethereum", "2024-03-11", 0.5)),
            importedOnYes(question),
        )
    }

    /** Of a long file, its first eight rows are offered, a long one cut. */
    @Test fun theFirstEightRowsAreOfferedAndALongOneIsCut() {
        val title = "Statement of account,all trades and fees,from 2024-01-01,to 2024-12-31,exported 2024-12-31"
        val rows = (1..9).joinToString("") { "2024-03-0$it 10:00:00,BTCUSDT,BUY,60000,0.01\n" }
        read(file("$title\n\n$rows"))
        val items = UiDialogs.items(next(null))
        assertEquals(9, items.size)
        assertEquals("Строка 1: Statement of account, all trades and fees, from 2024-01-01…", items[0])
        // The empty second line is passed over; the lines are the file's.
        assertEquals("Строка 3: 2024-03-01 10:00:00, BTCUSDT, BUY, 60000, 0.01", items[1])
        assertEquals("Строка 9: 2024-03-07 10:00:00, BTCUSDT, BUY, 60000, 0.01", items[7])
        assertEquals("Названий нет — выбрать колонки по номерам", items[8])
    }

    @Test fun cancellingTheQuestionOfNamesLeavesTheFileUnread() {
        read(file("hello,world\n1,2\n"))
        val names = next(null)
        val toasts = ShadowToast.shownToastCount()
        UiDialogs.negative(names).press()
        val until = System.currentTimeMillis() + 1_000
        while (System.currentTimeMillis() < until) {
            idle()
            Thread.sleep(10)
        }
        assertFalse(names.isShowing)
        assertTrue("No other dialog", ShadowDialog.getLatestDialog() === names)
        assertEquals("Not read again", toasts, ShadowToast.shownToastCount())
        verify(cloud, never()).importPortfolio(any(), any(), any(), any())
    }

    /** Names given to a file too narrow for trades: once no column is left, the file says what it lacks. */
    @Test fun aFileTooNarrowForTradesSaysWhatItLacksAfterTheAnswers() {
        read(file("hello,world\n1,2\n"))
        val names = next(null)
        // hello: the time; world: the pair. Nothing left for the side, the quantity and the price.
        val told = answered(names, 0, 0, 0, 0)
        assertEquals(
            listOf(
                "Файл сделок не прочитан",
                "В файле нет колонок: покупка или продажа, количество, цена",
                null,
                "Закрыть",
            ),
            said(told),
        )
        verify(cloud, never()).importPortfolio(any(), any(), any(), any())
    }

    @Test fun inEnglishTheRowOfNamesIsAskedInEnglish() {
        AppLanguage.use(true)
        read(file("hello,world\n1,2\n"))
        val names = next(null)
        assertEquals(
            "No row of the file names columns the app knows. Which row names the columns?",
            UiDialogs.title(names),
        )
        assertEquals(
            listOf("Line 1: hello, world", "Line 2: 1, 2", "No names: choose the columns by number"),
            UiDialogs.items(names),
        )
        assertEquals("Cancel", UiDialogs.negative(names).text)
        UiDialogs.choose(names, 2)
        assertEquals(listOf("Column 1: hello", "Column 2: world"), UiDialogs.items(next(names)))
    }
}
