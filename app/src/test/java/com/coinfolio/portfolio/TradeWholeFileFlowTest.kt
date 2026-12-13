package com.coinfolio.portfolio

import com.coinfolio.portfolio.domain.Portfolio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.never
import org.mockito.Mockito.verify

/**
 * A trades file without a column for the side or for the currency of its trades, read inside the app: the user may
 * say what every row holds instead, all purchases or all sales, every price in dollars or in another currency.
 */
class TradeWholeFileFlowTest : TradeFlowTest() {
    /** A file of the coin, its price and its quantity, with no side and no currency. */
    private val coinsOnly = "Date(UTC),Coin,Price,Executed\n2024-03-10 14:05:09,BTC,50000,0.02\n"

    @Test fun aFileWithoutSidesMayBeAllPurchases() {
        read(file("Date(UTC),Pair,Price,Executed\n2024-03-10 14:05:09,BTCUSDT,60000,0.01\n"))
        val side = next(null)
        assertEquals("Где в файле сказано, покупка это или продажа?", UiDialogs.title(side))
        // No column is left: only what every row holds is offered.
        assertEquals(listOf("Все сделки в файле — покупки", "Все сделки в файле — продажи"), UiDialogs.items(side))
        assertEquals("Отмена", UiDialogs.negative(side).text)
        UiDialogs.choose(side, 0)
        val bought = purchasesOnYes(next(side)).single()
        assertEquals(listOf<Any>("bitcoin", "2024-03-10", 0.01, 60_000.0), bought.let {
            listOf(it.coin, it.date, it.quantity, it.price)
        })
    }

    /** With a column left, it is offered first, then what every row may hold. */
    @Test fun aFileWithoutSidesMayBeAllSales() {
        read(file("Date(UTC),Pair,Price,Executed,Note\n2024-03-10 14:05:09,ETHUSDT,3000,1,from the app\n"))
        val side = next(null)
        assertEquals(
            listOf("Note: from the app", "Все сделки в файле — покупки", "Все сделки в файле — продажи"),
            UiDialogs.items(side),
        )
        UiDialogs.choose(side, 2)
        val question = next(side)
        val message = UiDialogs.message(question).orEmpty()
        assertTrue(message, message.startsWith("Покупок: 0. Продаж: 1."))
        UiDialogs.positive(question).press()
        idle()
        val ops = captor<Portfolio.BalanceOperation>()
        verify(cloud).importPortfolio(any(), any(), ops.capture(), any())
        assertEquals(listOf(listOf<Any>("ethereum", -1.0, 3000.0)), ops.value.map {
            listOf(it.coin, it.quantity, it.proceeds)
        })
    }

    /** The first of what every row may hold is the first answer after the columns left. */
    @Test fun aFileWithoutTheCurrencyMayHaveEveryPriceInDollars() {
        read(file("Date(UTC),Coin,Side,Price,Executed,Note\n2024-03-10 14:05:09,BTC,BUY,50000,0.02,from the app\n"))
        val currency = next(null)
        assertEquals("Где в файле валюта сделки?", UiDialogs.title(currency))
        assertEquals(
            listOf("Note: from the app", "Все цены и суммы — в долларах (USD)", "Все цены и суммы — в другой валюте…"),
            UiDialogs.items(currency),
        )
        UiDialogs.choose(currency, 1)
        val bought = purchasesOnYes(next(currency)).single()
        assertEquals(listOf<Any>("bitcoin", 0.02, 1000.0), listOf(bought.coin, bought.quantity, bought.invested))
        assertEquals("Dollars need no rate", emptyList<String>(), asked)
    }

    /**
     * Every price in another currency: the currency is chosen from those a purchase may be paid in, dollars left out,
     * and the side, missing too, is asked for after it.
     */
    @Test fun aFileWithoutTheCurrencyMayHaveEveryPriceInAnotherCurrency() {
        read(file(coinsOnly))
        val currency = next(null)
        UiDialogs.choose(currency, 1)
        val codes = next(currency)
        assertEquals("В какой валюте все цены и суммы файла?", UiDialogs.title(codes))
        val items = UiDialogs.items(codes)
        assertTrue(items.toString(), "EUR — евро" in items)
        assertFalse(items.toString(), items.any { it.startsWith("USD") })
        UiDialogs.choose(codes, items.indexOf("EUR — евро"))
        val side = next(codes)
        assertEquals("Где в файле сказано, покупка это или продажа?", UiDialogs.title(side))
        UiDialogs.choose(side, 0)
        val bought = purchasesOnYes(next(side)).single()
        // 0.02 at 50 000 euros, at 0.5 euro for a dollar.
        assertEquals(listOf<Any>("bitcoin", 0.02, 2000.0), listOf(bought.coin, bought.quantity, bought.invested))
        assertEquals(listOf("EUR"), asked)
    }

    /** A file that lacks a column nothing else can stand in for is refused at once, the side not asked for. */
    @Test fun withoutAColumnForWhatOnlyAColumnHoldsTheFileSaysWhatItLacks() {
        read(file("Date(UTC),Pair,Price\n2024-03-10 14:05:09,BTCUSDT,60000\n"))
        assertEquals(
            listOf("Файл сделок не прочитан", "В файле нет колонок: покупка или продажа, количество", null, "Закрыть"),
            said(next(null)),
        )
        verify(cloud, never()).importPortfolio(any(), any(), any(), any())
    }

    @Test fun inEnglishWhatEveryRowHoldsIsAskedInEnglish() {
        AppLanguage.use(true)
        read(file(coinsOnly))
        val currency = next(null)
        assertEquals("Where in the file is the currency of the trade?", UiDialogs.title(currency))
        assertEquals(
            listOf("Every price and total is in US dollars (USD)", "Every price and total is in another currency…"),
            UiDialogs.items(currency),
        )
        UiDialogs.choose(currency, 1)
        val codes = next(currency)
        assertEquals("Which currency is every price and total of the file in?", UiDialogs.title(codes))
        assertTrue(UiDialogs.items(codes).toString(), "EUR — Euro" in UiDialogs.items(codes))
        UiDialogs.choose(codes, UiDialogs.items(codes).indexOf("EUR — Euro"))
        val side = next(codes)
        assertEquals("Where does the file say whether a trade is a purchase or a sale?", UiDialogs.title(side))
        assertEquals(
            listOf("Every trade in the file is a purchase", "Every trade in the file is a sale"),
            UiDialogs.items(side),
        )
    }
}
