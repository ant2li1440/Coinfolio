package com.coinfolio.portfolio

import android.app.Activity
import android.content.Intent
import com.coinfolio.portfolio.domain.Portfolio
import java.io.File
import java.util.concurrent.CountDownLatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/**
 * A trades file from the picker to the cloud, inside the app: the picker is asked for a CSV file, the file chosen is
 * read with the app's prices and said in a question, «Импортировать» writes what it adds and «Отмена» nothing; a file
 * that is not a table of trades, or would sell more than is held, is refused, and a file read again adds nothing. What
 * the file leaves unclear, and the columns it lacks, are asked about before.
 */
class TradeFileFlowTest : TradeFlowTest() {
    /** The picker's answer comes back through the activity, as after a real choice. */
    @Test fun aFileChosenInThePickerIsRead() {
        fixture.activity.services.backupActions().trades.choose()
        val started = shadowOf(fixture.activity).nextStartedActivityForResult
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, started.intent.action)
        assertTrue(started.intent.categories.contains(Intent.CATEGORY_OPENABLE))
        assertTrue(started.intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES).orEmpty().contains("text/csv"))
        assertEquals(FileRequests.TRADES, fixture.activity.services.files().fileRequestKind)

        shadowOf(fixture.activity).receiveResult(started.intent, Activity.RESULT_OK, Intent().setData(file(TRADES)))
        assertEquals("Импортировать сделки?", UiDialogs.title(next(null)))
    }

    @Test fun theChosenFileIsSaidAndImportedOnYes() {
        val files = fixture.activity.services.files()
        files.asked(FileRequests.TRADES)
        files.answered(FileRequests.TRADES, Activity.RESULT_OK, Intent().setData(file(TRADES)))
        assertEquals("Читаю файл и ищу цены дней сделок…", ShadowToast.getTextOfLatestToast())
        val question = next(null)

        assertEquals(listOf("Импортировать сделки?", ADDS, "Отмена", "Импортировать"), said(question))
        UiDialogs.positive(question).press()
        idle()
        val buys = captor<Portfolio.Purchase>()
        val assets = captor<Portfolio.Asset>()
        val ops = captor<Portfolio.BalanceOperation>()
        verify(cloud).importPortfolio(buys.capture(), assets.capture(), ops.capture(), any())
        assertEquals(
            listOf(Triple("bitcoin", "2024-03-10", 600.6), Triple("bitcoin", "2024-03-10", 2000.0)),
            buys.value.map { Triple(it.coin, it.date, it.invested) },
        )
        assertEquals(
            listOf(listOf<Any>("ethereum", -1.0, 2997.0, "Из файла сделок")),
            ops.value.map { listOf(it.coin, it.quantity, it.proceeds, it.note) },
        )
        assertEquals(emptyList<Portfolio.Asset>(), assets.value)
        assertEquals("The euro's rate comes from the app's prices", listOf("EUR"), asked)
    }

    @Test fun cancellingWritesNothing() {
        read(file(TRADES))
        val question = next(null)
        UiDialogs.negative(question).press()
        idle()
        assertFalse(question.isShowing)
        verify(cloud, never()).importPortfolio(any(), any(), any(), any())
    }

    @Test fun aFileReadAgainAfterItsImportAddsNothing() {
        read(file(TRADES))
        val first = next(null)
        UiDialogs.positive(first).press()
        idle()
        val buys = captor<Portfolio.Purchase>()
        val ops = captor<Portfolio.BalanceOperation>()
        verify(cloud).importPortfolio(buys.capture(), any(), ops.capture(), any())
        @Suppress("UNCHECKED_CAST")
        (fixture.get("purchases") as MutableList<Portfolio.Purchase>).addAll(buys.value)
        @Suppress("UNCHECKED_CAST")
        (fixture.get("balanceOperations") as MutableList<Portfolio.BalanceOperation>).addAll(ops.value)

        read(file(TRADES))
        val again = next(first)
        assertEquals(listOf("Добавлять нечего", "Уже есть в портфеле — строк: 3.", null, "Закрыть"), said(again))
        UiDialogs.positive(again).press()
        idle()
        assertFalse(again.isShowing)
        verify(cloud).importPortfolio(any(), any(), any(), any())
    }

    /** The file is still being read when the account closes: on a busy machine it could be read by then. */
    @Test fun aFileReadForAnAccountNoLongerOpenIsDropped() {
        val closed = CountDownLatch(1)
        beforeRates = { closed.await() }
        read(file(TRADES))
        fixture.activity.account.next()
        closed.countDown()
        val until = System.currentTimeMillis() + 2_000
        while (System.currentTimeMillis() < until) {
            idle()
            Thread.sleep(10)
        }
        assertNull(ShadowDialog.getLatestDialog())
        assertEquals("Читаю файл и ищу цены дней сделок…", ShadowToast.getTextOfLatestToast())
    }

    @Test fun aFileOverTenMegabytesIsRefusedUnread() {
        val uri = file("")
        File(checkNotNull(uri.path)).writeText("a".repeat(10_000_001))
        read(uri)
        await("the refusal") { ShadowToast.getTextOfLatestToast().startsWith("Импорт не выполнен") }
        assertEquals("Импорт не выполнен: Файл больше 10 МБ", ShadowToast.getTextOfLatestToast())
        assertNull(ShadowDialog.getLatestDialog())
    }

    /** An empty file: no row of it can name the columns (a file with rows is asked about, see TradeColumnFlowTest). */
    @Test fun aFileThatIsNotATableOfTradesSaysWhy() {
        read(file(""))
        val told = next(null)
        assertEquals(
            listOf("Файл сделок не прочитан", "В файле нет строки с названиями колонок сделок", null, "Закрыть"),
            said(told),
        )
        verify(cloud, never()).importPortfolio(any(), any(), any(), any())
    }

    @Test fun aFileThatWouldSellMoreThanIsHeldIsRefused() {
        read(file("$HEADER\n2024-03-10 15:00:00,BTCUSDT,SELL,60000,100,6000000,,,9\n"))
        await("the refusal") { ShadowToast.getTextOfLatestToast().startsWith("Импорт не выполнен") }
        assertTrue(ShadowToast.getTextOfLatestToast(), ShadowToast.getTextOfLatestToast()
            .startsWith("Импорт не выполнен: Недостаточно BTC."))
        assertNull(ShadowDialog.getLatestDialog())
        verify(cloud, never()).importPortfolio(any(), any(), any(), any())
    }

    /** «1,234» is a thousand and more with a point, a little over one with a comma: the user is asked which. */
    @Test fun aNumberReadEitherWayIsAskedAboutAndTheFileReadAsTheUserSays() {
        read(file("Date(UTC);Pair;Side;Price;Executed\n2024-03-10 14:05:09;BTCUSDT;BUY;60000;1,234\n"))
        val asked = next(null)
        assertEquals(
            "В файле есть число «1,234». Что в числах файла отделяет дробную часть?",
            UiDialogs.title(asked),
        )
        assertEquals(listOf("Точка, как в 1,234.56", "Запятая, как в 1\u00A0234,56"), UiDialogs.items(asked))
        assertEquals("Отмена", UiDialogs.negative(asked).text)
        val toasts = ShadowToast.shownToastCount()
        UiDialogs.choose(asked, 1)
        val question = next(asked)
        assertEquals("Read again, said again", toasts + 1, ShadowToast.shownToastCount())
        assertEquals("Читаю файл и ищу цены дней сделок…", ShadowToast.getTextOfLatestToast())
        assertEquals(listOf(Triple("bitcoin", "2024-03-10", 1.234)), importedOnYes(question))
    }

    /** 03/04/2024 is the 3rd of April day first, the 4th of March month first: each answer says its day. */
    @Test fun aDateReadEitherWayIsAskedAboutWithTheDayEachAnswerMakes() {
        read(file("$HEADER\n03/04/2024 15:00:00,BTCUSDT,BUY,60000,0.01,600,,,7\n"))
        val asked = next(null)
        assertEquals(
            "В файле есть дата «03/04/2024 15:00:00». Что в датах файла идёт первым?",
            UiDialogs.title(asked),
        )
        assertEquals(listOf("Сначала день: 3 апреля 2024", "Сначала месяц: 4 марта 2024"), UiDialogs.items(asked))
        UiDialogs.choose(asked, 1)
        assertEquals(listOf(Triple("bitcoin", "2024-03-04", 0.01)), importedOnYes(next(asked)))
    }

    @Test fun aFileUnclearInBothIsAskedAboutBothInTurn() {
        read(file("Date(UTC);Pair;Side;Price;Executed\n03/04/2024;BTCUSDT;BUY;60000;1,234\n"))
        val mark = next(null)
        UiDialogs.choose(mark, 0)
        val order = next(mark)
        assertEquals("В файле есть дата «03/04/2024». Что в датах файла идёт первым?", UiDialogs.title(order))
        UiDialogs.choose(order, 0)
        assertEquals(listOf(Triple("bitcoin", "2024-04-03", 1234.0)), importedOnYes(next(order)))
    }

    /** Dates that disagree: one is a day only day first, and the answer that makes it none says so. */
    @Test fun anAnswerThatMakesADateNoDaySaysSo() {
        read(file("$HEADER\n25/03/2024,BTCUSDT,BUY,60000,0.01,600,,,7\n03/25/2024,BTCUSDT,BUY,60000,0.02,1200,,,8\n"))
        val asked = next(null)
        assertEquals(listOf("Сначала день: 25 марта 2024", "Сначала месяц: такой даты нет"), UiDialogs.items(asked))
        UiDialogs.choose(asked, 0)
        assertEquals(listOf(Triple("bitcoin", "2024-03-25", 0.01)), importedOnYes(next(asked)))
    }

    @Test fun cancellingAQuestionLeavesTheFileUnread() {
        read(file("$HEADER\n03/04/2024,BTCUSDT,BUY,60000,0.01,600,,,7\n"))
        val asked = next(null)
        UiDialogs.negative(asked).press()
        val until = System.currentTimeMillis() + 1_000
        while (System.currentTimeMillis() < until) {
            idle()
            Thread.sleep(10)
        }
        assertFalse(asked.isShowing)
        assertTrue("No other dialog", ShadowDialog.getLatestDialog() === asked)
        verify(cloud, never()).importPortfolio(any(), any(), any(), any())
    }

    @Test fun inEnglishTheQuestionsAreInEnglish() {
        AppLanguage.use(true)
        read(file("Date(UTC);Pair;Side;Price;Executed\n03/04/2024;BTCUSDT;BUY;60000;1,234\n"))
        val mark = next(null)
        assertEquals(
            "The file has the number “1,234”. What separates the fraction in the file's numbers?",
            UiDialogs.title(mark),
        )
        assertEquals(listOf("A point, as in 1,234.56", "A comma, as in 1\u00A0234,56"), UiDialogs.items(mark))
        assertEquals("Cancel", UiDialogs.negative(mark).text)
        UiDialogs.choose(mark, 1)
        val order = next(mark)
        assertEquals(
            "The file has the date “03/04/2024”. Which comes first in the file's dates?",
            UiDialogs.title(order),
        )
        assertEquals(listOf("Day first: 3 April 2024", "Month first: 4 March 2024"), UiDialogs.items(order))
    }

    /** A column the app does not know is offered for what the rows lack, with its first value. */
    @Test fun aMissingPriceIsAskedForAmongTheColumnsLeft() {
        read(file("Date(UTC),Pair,Side,Kurs,Executed\n2024-03-10 14:05:09,BTCUSDT,BUY,60000,0.01\n"))
        val asked = next(null)
        assertEquals("Какая колонка файла — это цена одной монеты или сумма сделки?", UiDialogs.title(asked))
        assertEquals(listOf("Kurs: 60000"), UiDialogs.items(asked))
        assertEquals("Отмена", UiDialogs.negative(asked).text)
        UiDialogs.choose(asked, 0)
        val what = next(asked)
        assertEquals("Что в колонке «Kurs»?", UiDialogs.title(what))
        assertEquals(listOf("Цена одной монеты", "Сумма сделки без комиссии"), UiDialogs.items(what))
        assertEquals("Отмена", UiDialogs.negative(what).text)
        val toasts = ShadowToast.shownToastCount()
        UiDialogs.choose(what, 0)
        val question = next(what)
        assertEquals("Read again, said again", toasts + 1, ShadowToast.shownToastCount())
        assertEquals("Читаю файл и ищу цены дней сделок…", ShadowToast.getTextOfLatestToast())
        val bought = purchasesOnYes(question).single()
        assertEquals(listOf("bitcoin", "2024-03-10"), listOf(bought.coin, bought.date))
        assertEquals(listOf(0.01, 60_000.0), listOf(bought.quantity, bought.price))
    }

    @Test fun aColumnGivenForThePriceMayBeTheTotal() {
        read(file("Date(UTC),Pair,Side,Kurs,Executed\n2024-03-10 14:05:09,BTCUSDT,BUY,600,0.01\n"))
        val asked = next(null)
        UiDialogs.choose(asked, 0)
        val what = next(asked)
        UiDialogs.choose(what, 1)
        val bought = purchasesOnYes(next(what)).single()
        assertEquals(listOf(0.01, 60_000.0), listOf(bought.quantity, bought.price))
    }

    /**
     * A market given as only the coin leaves its currency to ask for, among the columns still left, or as what every
     * price is in (TradeWholeFileFlowTest).
     */
    @Test fun aColumnGivenForTheMarketMayBeOnlyTheCoinThenItsCurrencyIsAskedFor() {
        read(file("Date(UTC),Ticker,Cur,Side,Price,Executed\n2024-03-10 14:05:09,BTC,USDT,BUY,60000,0.01\n"))
        val market = next(null)
        assertEquals("Какая колонка файла — это пара (например, BTCUSDT) или монета?", UiDialogs.title(market))
        assertEquals(listOf("Ticker: BTC", "Cur: USDT"), UiDialogs.items(market))
        val toasts = ShadowToast.shownToastCount()
        UiDialogs.choose(market, 0)
        val what = next(market)
        assertEquals("Что в колонке «Ticker»?", UiDialogs.title(what))
        assertEquals(
            listOf("Пара, например BTCUSDT или BTC-USDT", "Только монета, например BTC"),
            UiDialogs.items(what),
        )
        UiDialogs.choose(what, 1)
        val currency = next(what)
        assertEquals("Где в файле валюта сделки?", UiDialogs.title(currency))
        assertEquals(
            listOf("Cur: USDT", "Все цены и суммы — в долларах (USD)", "Все цены и суммы — в другой валюте…"),
            UiDialogs.items(currency),
        )
        assertEquals("Not read again before the last answer", toasts, ShadowToast.shownToastCount())
        UiDialogs.choose(currency, 0)
        val question = next(currency)
        assertEquals("Read again once, after the last answer", toasts + 1, ShadowToast.shownToastCount())
        assertEquals(listOf(Triple("bitcoin", "2024-03-10", 0.01)), importedOnYes(question))
    }

    @Test fun aColumnWithoutANameIsCalledByItsNumber() {
        read(file("Date(UTC),Pair,Side,Price,\n2024-03-10 14:05:09,BTCUSDT,BUY,60000,0.01\n"))
        val asked = next(null)
        assertEquals("Какая колонка файла — это «количество»?", UiDialogs.title(asked))
        assertEquals(listOf("Колонка 5: 0.01"), UiDialogs.items(asked))
        UiDialogs.choose(asked, 0)
        assertEquals(listOf(Triple("bitcoin", "2024-03-10", 0.01)), importedOnYes(next(asked)))
    }

    /** With no column left for what the rows lack, before any question or after an answer, the file says so. */
    @Test fun withNoColumnLeftTheFileSaysWhatItLacks() {
        read(file("Date(UTC),Pair,Side,Price\n2024-03-10 14:05:09,BTCUSDT,BUY,60000\n"))
        val told = next(null)
        assertEquals(listOf("Файл сделок не прочитан", "В файле нет колонок: количество", null, "Закрыть"), said(told))
        UiDialogs.positive(told).press()
        // Ticker, a pair, takes the last column: none is left for the quantity.
        read(file("Date(UTC),Ticker,Side,Price\n2024-03-10 14:05:09,BTCUSDT,BUY,60000\n"))
        val market = next(told)
        UiDialogs.choose(market, 0)
        val what = next(market)
        UiDialogs.choose(what, 0)
        assertEquals(
            listOf("Файл сделок не прочитан", "В файле нет колонок: количество", null, "Закрыть"),
            said(next(what)),
        )
        verify(cloud, never()).importPortfolio(any(), any(), any(), any())
    }

    @Test fun cancellingAColumnQuestionLeavesTheFileUnread() {
        read(file("Date(UTC),Pair,Side,Kurs,Executed\n2024-03-10 14:05:09,BTCUSDT,BUY,60000,0.01\n"))
        val asked = next(null)
        UiDialogs.choose(asked, 0)
        val what = next(asked)
        val toasts = ShadowToast.shownToastCount()
        UiDialogs.negative(what).press()
        val until = System.currentTimeMillis() + 1_000
        while (System.currentTimeMillis() < until) {
            idle()
            Thread.sleep(10)
        }
        assertFalse(what.isShowing)
        assertTrue("No other dialog", ShadowDialog.getLatestDialog() === what)
        assertEquals("Not read again", toasts, ShadowToast.shownToastCount())
        verify(cloud, never()).importPortfolio(any(), any(), any(), any())
    }

    /** The columns the user gave are kept while the numbers are asked about, and the file is read with both. */
    @Test fun theColumnsGivenAreKeptWhenTheNumbersAreAskedAbout() {
        read(file("Date(UTC);Pair;Side;Kurs;Executed\n2024-03-10 14:05:09;BTCUSDT;BUY;60000;1,234\n"))
        val asked = next(null)
        UiDialogs.choose(asked, 0)
        val what = next(asked)
        UiDialogs.choose(what, 0)
        val mark = next(what)
        assertEquals(
            "В файле есть число «1,234». Что в числах файла отделяет дробную часть?",
            UiDialogs.title(mark),
        )
        UiDialogs.choose(mark, 1)
        val bought = purchasesOnYes(next(mark)).single()
        assertEquals(listOf(1.234, 60_000.0), listOf(bought.quantity, bought.price))
    }

    @Test fun inEnglishTheColumnQuestionsAreInEnglish() {
        AppLanguage.use(true)
        read(file("Date(UTC),Ticker,Side,Kurs,\n2024-03-10 14:05:09,BTCUSDT,BUY,60000,0.01\n"))
        val market = next(null)
        assertEquals("Which column of the file is the pair (such as BTCUSDT) or the coin?", UiDialogs.title(market))
        assertEquals(listOf("Ticker: BTCUSDT", "Kurs: 60000", "Column 5: 0.01"), UiDialogs.items(market))
        assertEquals("Cancel", UiDialogs.negative(market).text)
        UiDialogs.choose(market, 0)
        val what = next(market)
        assertEquals("What is in the column “Ticker”?", UiDialogs.title(what))
        assertEquals(
            listOf("A pair, such as BTCUSDT or BTC-USDT", "Only the coin, such as BTC"),
            UiDialogs.items(what),
        )
        UiDialogs.choose(what, 0)
        val quantity = next(what)
        assertEquals("Which column of the file is “quantity”?", UiDialogs.title(quantity))
        assertEquals(listOf("Kurs: 60000", "Column 5: 0.01"), UiDialogs.items(quantity))
        UiDialogs.choose(quantity, 1)
        val price = next(quantity)
        assertEquals(
            "Which column of the file is the price of one coin or the total of the trade?",
            UiDialogs.title(price),
        )
        UiDialogs.choose(price, 0)
        val kind = next(price)
        assertEquals("What is in the column “Kurs”?", UiDialogs.title(kind))
        assertEquals(listOf("The price of one coin", "The total of the trade, without the fee"), UiDialogs.items(kind))
    }

    @Test fun withAmountsHiddenNothingIsRead() {
        fixture.set("balancesHidden", true)
        read(file(TRADES))
        idle()
        assertEquals("Сначала покажите суммы.", ShadowToast.getTextOfLatestToast())
        assertNull(ShadowDialog.getLatestDialog())
        assertEquals(emptyList<String>(), asked)
    }
}
