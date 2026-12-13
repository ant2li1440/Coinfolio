package com.coinfolio.portfolio

import android.app.Dialog
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.clearInvocations

/**
 * The columns a trades file is imported with, when the user said them, are kept for the next file whose columns are
 * named the same: it is read with them at once, and its question says so. Nothing is kept before the import.
 */
class TradeColumnMemoryFlowTest : TradeFlowTest() {
    private val recalled = "Колонки прочитаны так, как вы указали при прошлом импорте файла с такими же названиями " +
        "колонок; проверить их можно кнопкой «Колонки»."

    private val adds = "Покупок: 1. Продаж: 0.\n\n" +
        "Записи из файла добавятся в портфель; то, что в нём уже есть, не изменится."

    /** A file whose «Amount» the app takes for the quantity, though the quantity is in «Filled». */
    private val amounts = "Date(UTC),Pair,Side,Price,Filled,Amount\n2024-03-10 14:05:09,BTCUSDT,BUY,60000,0.01,600\n"

    /** [amounts] read, its quantity corrected to «Filled» with «Колонки»: the question about the file read again. */
    private fun corrected(): Dialog {
        read(file(amounts))
        val question = next(null)
        assertEquals(listOf("Импортировать сделки?", adds, "Отмена", "Импортировать"), said(question))
        UiDialogs.neutral(question).press()
        val review = next(question)
        UiDialogs.choose(review, 3)
        val quantity = next(review)
        UiDialogs.choose(quantity, 4)
        return next(quantity)
    }

    /** What «Колонки» shows for [question]: the list of the columns. */
    private fun columnsOf(question: Dialog): Dialog {
        UiDialogs.neutral(question).press()
        return next(question)
    }

    /** Corrected and imported, the next file named the same is read with the correction at once, and says so. */
    @Test fun theColumnsSaidAreKeptOnceTheFileIsImported() {
        val first = corrected()
        assertEquals(adds, UiDialogs.message(first))
        assertEquals(listOf(0.01), purchasesOnYes(first).map { it.quantity })
        clearInvocations(cloud)
        read(file("Exported 2024-04-01\n" + amounts.replace("0.01,600", "0.02,1200")))
        val again = next(first)
        assertEquals(listOf("Импортировать сделки?", "$adds\n\n$recalled", "Отмена", "Импортировать"), said(again))
        assertEquals(listOf(0.02), purchasesOnYes(again).map { it.quantity })
    }

    /** The columns said are kept only when the file is imported: after «Отмена» the next file is read as before. */
    @Test fun nothingIsKeptWithoutTheImport() {
        val first = corrected()
        UiDialogs.negative(first).press()
        read(file(amounts))
        val again = next(first)
        assertEquals(adds, UiDialogs.message(again))
        assertEquals("количество — Amount", UiDialogs.items(columnsOf(again))[3])
    }

    /**
     * What the user said every row holds is kept too, and asked no more for a file named the same; a file named
     * otherwise is asked about as before.
     */
    @Test fun whatEveryRowHoldsIsKeptForAFileNamedTheSameOnly() {
        read(file("Date(UTC),Coin,Price,Executed\n2024-03-10 14:05:09,BTC,60000,0.01\n"))
        val currency = next(null)
        assertEquals("Где в файле валюта сделки?", UiDialogs.title(currency))
        UiDialogs.choose(currency, 0)
        val side = next(currency)
        UiDialogs.choose(side, 0)
        val first = next(side)
        assertEquals(adds, UiDialogs.message(first))
        assertEquals(listOf(600.0), purchasesOnYes(first).map { it.invested })
        clearInvocations(cloud)
        read(file("Date(UTC),Coin,Price,Executed\n2024-03-11 10:00:00,ETH,3000,1\n"))
        val again = next(first)
        assertEquals("$adds\n\n$recalled", UiDialogs.message(again))
        val review = columnsOf(again)
        val lines = UiDialogs.items(review)
        assertEquals(
            listOf("валюта сделки — все в USD", "покупка или продажа — все покупки"),
            listOf(lines[2], lines[3]),
        )
        read(file("Date(UTC),Coin,Price,Quantity\n2024-03-11 10:00:00,ETH,3000,1\n"))
        assertEquals("Где в файле валюта сделки?", UiDialogs.title(next(review)))
    }
}
