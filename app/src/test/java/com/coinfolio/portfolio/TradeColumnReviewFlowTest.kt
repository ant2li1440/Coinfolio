package com.coinfolio.portfolio

import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.shadows.ShadowToast

/**
 * What a trades file's columns were read as, shown from what it adds inside the app with «Колонки», and corrected:
 * each line asks which column holds it instead, and the file is read again with the answer.
 */
class TradeColumnReviewFlowTest : TradeFlowTest() {
    /** The lines of what the columns of [HEADER] were read as. */
    private val headerLines = listOf(
        "дата и время — Date(UTC)",
        "пара (например, BTCUSDT) — Pair",
        "покупка или продажа — Side",
        "количество — Executed",
        "цена — Price",
        "сумма — Total",
        "комиссия — Fee",
        "валюта комиссии — Fee Asset",
        "номер сделки — Trade ID",
    )

    /** «Колонки» on the question shows what each column was read as; «Назад» asks the question again, unread. */
    @Test fun theColumnsAreShownFromTheQuestionAndBackAsksItAgain() {
        read(file(TRADES))
        val question = next(null)
        assertEquals("Колонки", UiDialogs.neutral(question).text)
        val toasts = ShadowToast.shownToastCount()
        UiDialogs.neutral(question).press()
        val review = next(question)
        assertEquals("Что в колонках файла. Нажмите строку, чтобы поправить.", UiDialogs.title(review))
        assertEquals(headerLines, UiDialogs.items(review))
        assertEquals("Назад", UiDialogs.negative(review).text)
        UiDialogs.negative(review).press()
        val again = next(review)
        assertEquals(listOf("Импортировать сделки?", ADDS, "Отмена", "Импортировать"), said(again))
        assertEquals("Not read again", toasts, ShadowToast.shownToastCount())
    }

    /** A column read wrong: every column of the file is offered for it, and the file is read again with the answer. */
    @Test fun aColumnReadWrongIsCorrectedAndTheFileReadAgain() {
        read(file("Date(UTC),Pair,Side,Price,Filled,Amount\n2024-03-10 14:05:09,BTCUSDT,BUY,60000,0.01,600\n"))
        val question = next(null)
        UiDialogs.neutral(question).press()
        val review = next(question)
        // Amount is taken for the quantity: 600 bitcoins.
        assertEquals("количество — Amount", UiDialogs.items(review)[3])
        UiDialogs.choose(review, 3)
        val quantity = next(review)
        assertEquals("Какая колонка файла — это «количество»?", UiDialogs.title(quantity))
        // No «Нет такой колонки»: the file is not read without a quantity.
        assertEquals(
            listOf(
                "Date(UTC): 2024-03-10 14:05:09", "Pair: BTCUSDT", "Side: BUY", "Price: 60000", "Filled: 0.01",
                "Amount: 600",
            ),
            UiDialogs.items(quantity),
        )
        val toasts = ShadowToast.shownToastCount()
        UiDialogs.choose(quantity, 4)
        val corrected = next(quantity)
        assertEquals("Read again", toasts + 1, ShadowToast.shownToastCount())
        val bought = purchasesOnYes(corrected).single()
        assertEquals(listOf(0.01, 60_000.0), listOf(bought.quantity, bought.price))
    }

    /** What the file is read without, a fee, may be left in no column. */
    @Test fun whatTheFileIsReadWithoutMayBeInNoColumn() {
        read(file(TRADES))
        val question = next(null)
        UiDialogs.neutral(question).press()
        val review = next(question)
        UiDialogs.choose(review, 6)
        val fee = next(review)
        assertEquals("Какая колонка файла — это «комиссия»?", UiDialogs.title(fee))
        val items = UiDialogs.items(fee)
        assertEquals(10, items.size)
        assertEquals("Fee: 0.6", items[6])
        assertEquals("Нет такой колонки", items[9])
        UiDialogs.choose(fee, 9)
        assertEquals(listOf(600.0, 2000.0), purchasesOnYes(next(fee)).map { it.invested })
    }

    /**
     * A file that adds nothing, its market taken for a pair that is only the coin, offers «Колонки» too; the column
     * given as only the coin, its quote is the file's, and the lines say the coin and its quote.
     */
    @Test fun aFileThatAddsNothingOffersTheColumnsToo() {
        read(file("Date(UTC),Symbol,Quote,Side,Price,Executed\n2024-03-10 14:05:09,BTC,USDT,BUY,60000,0.01\n"))
        val told = next(null)
        assertEquals("Добавлять нечего", UiDialogs.title(told))
        assertEquals("Колонки", UiDialogs.neutral(told).text)
        UiDialogs.neutral(told).press()
        val review = next(told)
        assertEquals(
            listOf(
                "дата и время — Date(UTC)", "пара (например, BTCUSDT) — Symbol", "покупка или продажа — Side",
                "количество — Executed", "цена — Price", "сумма — нет", "комиссия — нет", "валюта комиссии — нет",
                "номер сделки — нет",
            ),
            UiDialogs.items(review),
        )
        UiDialogs.choose(review, 1)
        val market = next(review)
        assertEquals("Какая колонка файла — это пара (например, BTCUSDT) или монета?", UiDialogs.title(market))
        UiDialogs.choose(market, 1)
        val what = next(market)
        UiDialogs.choose(what, 1)
        val question = next(what)
        UiDialogs.neutral(question).press()
        val corrected = next(question)
        assertEquals(
            listOf("дата и время — Date(UTC)", "монета — Symbol", "валюта сделки — Quote"),
            UiDialogs.items(corrected).take(3),
        )
        // The coin is asked about as the market is: a pair, or only the coin.
        UiDialogs.choose(corrected, 1)
        val coin = next(corrected)
        assertEquals("Какая колонка файла — это пара (например, BTCUSDT) или монета?", UiDialogs.title(coin))
        UiDialogs.choose(coin, 1)
        val kind = next(coin)
        assertEquals("Только монета, например BTC", UiDialogs.items(kind)[1])
        UiDialogs.choose(kind, 1)
        assertEquals(listOf(Triple("bitcoin", "2024-03-10", 0.01)), importedOnYes(next(kind)))
    }

    /** What every row holds is said in its line, and may be changed: every price in euros, then in dollars. */
    @Test fun whatEveryRowHoldsIsShownAndMayBeChanged() {
        read(file("Date(UTC),Coin,Price,Executed\n2024-03-10 14:05:09,BTC,50000,0.02\n"))
        val currency = next(null)
        UiDialogs.choose(currency, 1)
        val codes = next(currency)
        UiDialogs.choose(codes, UiDialogs.items(codes).indexOf("EUR — евро"))
        val side = next(codes)
        UiDialogs.choose(side, 0)
        val question = next(side)
        UiDialogs.neutral(question).press()
        val review = next(question)
        assertEquals(
            listOf(
                "дата и время — Date(UTC)", "монета — Coin", "валюта сделки — все в EUR",
                "покупка или продажа — все покупки", "количество — Executed", "цена — Price", "сумма — нет",
                "комиссия — нет", "валюта комиссии — нет", "номер сделки — нет",
            ),
            UiDialogs.items(review),
        )
        UiDialogs.choose(review, 2)
        val again = next(review)
        assertEquals("Где в файле валюта сделки?", UiDialogs.title(again))
        assertEquals(
            listOf(
                "Date(UTC): 2024-03-10 14:05:09", "Coin: BTC", "Price: 50000", "Executed: 0.02",
                "Все цены и суммы — в долларах (USD)", "Все цены и суммы — в другой валюте…",
            ),
            UiDialogs.items(again),
        )
        UiDialogs.choose(again, 4)
        assertEquals(listOf(1000.0), purchasesOnYes(next(again)).map { it.invested })
    }

    /** In English; all sales; a role in no column is offered every column, without «No such column». */
    @Test fun inEnglishTheColumnsAreShownInEnglish() {
        AppLanguage.use(true)
        read(file("Date(UTC),Pair,Price,Executed\n2024-03-10 14:05:09,ETHUSDT,3000,1\n"))
        val side = next(null)
        UiDialogs.choose(side, 1)
        val question = next(side)
        assertEquals("Columns", UiDialogs.neutral(question).text)
        UiDialogs.neutral(question).press()
        val review = next(question)
        assertEquals("What the file's columns hold. Tap a line to change it.", UiDialogs.title(review))
        assertEquals(
            listOf(
                "date and time — Date(UTC)", "pair (such as BTCUSDT) — Pair", "buy or sell — all sales",
                "quantity — Executed", "price — Price", "total — none", "fee — none", "currency of the fee — none",
                "trade number — none",
            ),
            UiDialogs.items(review),
        )
        assertEquals("Back", UiDialogs.negative(review).text)
        UiDialogs.choose(review, 6)
        val fee = next(review)
        assertEquals("Which column of the file is “fee”?", UiDialogs.title(fee))
        assertEquals(
            listOf("Date(UTC): 2024-03-10 14:05:09", "Pair: ETHUSDT", "Price: 3000", "Executed: 1"),
            UiDialogs.items(fee),
        )
    }
}
