package com.coinfolio.portfolio

import android.app.Dialog
import com.coinfolio.portfolio.CoinForms.Companion.COIN
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The numbers of the swap form ([SwapDeal]): the coins given, the price of the coin received, the coins received and
 * the value. What is typed stays; the rest is worked out from it at the prices of both coins on the day of the swap.
 * One erased stays empty while the cursor is in it.
 */
class SwapNumbersTest : SwapFormCase() {
    /** What the four fields hold: given, price, received, value. */
    private fun numbers(dialog: Dialog): List<String> =
        listOf(GIVEN, PRICE, RECEIVED, VALUE).map { fields(dialog)[it].text }

    /** The line under the value that says where it comes from: the text over the preview. */
    private fun valueNote(dialog: Dialog): String = texts(dialog).let { it[it.indexOf(preview(dialog)) - 1] }

    /** Deletes all of the field with the cursor, a character at a time, as a finger on the keyboard's delete does. */
    private fun erase(dialog: Dialog, at: Int) {
        repeat(fields(dialog)[at].text.length) {
            assertTrue(UiFields.delete(dialog.window!!.decorView, UiFields.Deleting.TEXT))
            settle()
        }
    }

    /** «Макс» gives all the coins held, to the last digit, as if they were typed; the rest is worked out from them. */
    @Test fun allTheCoinsHeldAreGivenAtATap() {
        coin.quotes["ethereum"] = 3_000.0
        val dialog = open()
        choose(dialog, "Выбрать монету, которую получаете", "ethereum")
        paste(dialog, GIVEN, "0.1")
        val all = UiNodes.find(dialog.window!!.decorView, "Макс")!!
        assertTrue(all.enabled && all.click())
        settle()
        assertEquals(listOf("0.5", "3000", "10", "30000.00"), numbers(dialog))
        assertTrue(preview(dialog), preview(dialog).startsWith("Остаток BTC: 0,5 → 0\n"))
        paste(dialog, RECEIVED, "9")
        assertEquals("Typed: they stay", listOf("0.5", "3333.33", "9", "30000.00"), numbers(dialog))
    }

    /** With the coins received alone typed, their price gives the value and the value the coins given. */
    @Test fun theCoinsReceivedAloneGiveAllTheRest() {
        coin.quotes["ethereum"] = 3_000.0
        val dialog = open()
        choose(dialog, "Выбрать монету, которую получаете", "ethereum")
        assertEquals("Стоимость по текущей цене BTC. Её можно исправить.", valueNote(dialog))
        tap(dialog, RECEIVED)
        press(dialog, "2")
        assertEquals(listOf("0.1", "3000", "2", "6000.00"), numbers(dialog))
        assertEquals("Текущая цена ETH. Её можно исправить.", priceNote(dialog))
        assertEquals("Стоимость по полученным монетам и их цене.", valueNote(dialog))
        press(dialog, "4")
        assertEquals("As they are typed", listOf("1.2", "3000", "24", "72000.00"), numbers(dialog))
        paste(dialog, RECEIVED, "2")
        tap(dialog, PRICE)
        paste(dialog, PRICE, "1500")
        assertEquals("At a price typed", listOf("0.05", "1500", "2", "3000.00"), numbers(dialog))
        paste(dialog, PRICE, "1800")
        assertEquals("Typed on: the coins stay", listOf("0.06", "1800", "2", "3600.00"), numbers(dialog))
        paste(dialog, GIVEN, "0.05")
        assertEquals("What is given is typed too", listOf("0.05", "1800", "2", "3600.00"), numbers(dialog))
        assertEquals("Стоимость по полученным монетам и их цене.", valueNote(dialog))
        paste(dialog, RECEIVED, "3")
        assertEquals("The price typed stays", listOf("0.05", "1800", "3", "5400.00"), numbers(dialog))
        paste(dialog, RECEIVED, "2")
        paste(dialog, VALUE, "3000")
        assertEquals("The value typed: the price is the deal's", listOf("0.05", "1500", "2", "3000"), numbers(dialog))
        assertEquals("Стоимость введена вручную.", valueNote(dialog))
        save(dialog)
        val (purchase, sale) = coin.swaps.single()
        assertEquals(listOf(0.05, 2.0, 3_000.0), listOf(sale.soldQuantity(), purchase.quantity, sale.proceeds))
    }

    /** The price erased for another: until it is typed, the coins received are worth the day's. */
    @Test fun thePriceErasedLeavesTheDaysInTheValue() {
        coin.quotes["ethereum"] = 3_000.0
        val dialog = open()
        choose(dialog, "Выбрать монету, которую получаете", "ethereum")
        tap(dialog, RECEIVED)
        press(dialog, "2")
        tap(dialog, PRICE)
        erase(dialog, PRICE)
        assertEquals(listOf("0.1", "", "2", "6000.00"), numbers(dialog))
        press(dialog, "1500")
        assertEquals(listOf("0.05", "1500", "2", "3000.00"), numbers(dialog))
    }

    /** The value typed alone gives the coins given and the coins received. */
    @Test fun theValueAloneGivesBothCoins() {
        coin.quotes["ethereum"] = 3_000.0
        val dialog = open()
        choose(dialog, "Выбрать монету, которую получаете", "ethereum")
        tap(dialog, VALUE)
        press(dialog, "600")
        assertEquals(listOf("0.01", "3000", "0.2", "600"), numbers(dialog))
    }

    /**
     * What the form filled in and the user erases stays empty while the cursor is in it, so another number can be
     * typed there; the cursor gone, it is worked out again.
     */
    @Test fun aNumberErasedIsNotFilledInUnderTheCursor() {
        coin.quotes["ethereum"] = 3_000.0
        val dialog = open()
        choose(dialog, "Выбрать монету, которую получаете", "ethereum")
        tap(dialog, GIVEN)
        press(dialog, "0.1")
        assertEquals(listOf("0.1", "3000", "2", "6000.00"), numbers(dialog))
        tap(dialog, RECEIVED)
        erase(dialog, RECEIVED)
        assertEquals("Erased", listOf("0.1", "3000", "", "6000.00"), numbers(dialog))
        press(dialog, "1.9")
        assertEquals("Another typed", listOf("0.1", "3157.89", "1.9", "6000.00"), numbers(dialog))
        erase(dialog, RECEIVED)
        assertEquals("Erased again", listOf("0.1", "3000", "", "6000.00"), numbers(dialog))
        tap(dialog, PRICE)
        assertEquals("The cursor gone", listOf("0.1", "3000", "2", "6000.00"), numbers(dialog))
        erase(dialog, PRICE)
        assertEquals("The price; the coins keep to it", listOf("0.1", "", "2", "6000.00"), numbers(dialog))
        press(dialog, "2500")
        assertEquals(listOf("0.1", "2500", "2.4", "6000.00"), numbers(dialog))
        erase(dialog, PRICE)
        tap(dialog, VALUE)
        assertEquals("The price again", listOf("0.1", "3000", "2", "6000.00"), numbers(dialog))
        erase(dialog, VALUE)
        assertEquals("The value; the coins keep to it", listOf("0.1", "3000", "2", ""), numbers(dialog))
        press(dialog, "3000")
        assertEquals(listOf("0.1", "3000", "1", "3000"), numbers(dialog))
        tap(dialog, GIVEN)
        erase(dialog, GIVEN)
        assertEquals("The coins given, with the value typed", listOf("", "3000", "1", "3000"), numbers(dialog))
        tap(dialog, PRICE)
        assertEquals("Worked out from it", listOf("0.05", "3000", "1", "3000"), numbers(dialog))
    }

    /** The coins given are worth what they were on the day of the swap, as the coin received is. */
    @Test fun theValueIsAtThePriceOfTheDay() {
        coin.closes["$COIN 2026-05-20"] = 80_000.0
        coin.closes["ethereum 2026-05-20"] = 4_000.0
        val dialog = open()
        choose(dialog, "Выбрать монету, которую получаете", "ethereum")
        paste(dialog, GIVEN, "0.1")
        assertEquals("6000.00", fields(dialog)[VALUE].text)
        paste(dialog, DATE, "20-05-2026")
        assertEquals("Ищем цену BTC на 20-05-2026…", valueNote(dialog))
        assertEquals("Not today's, while the day's is looked up", listOf("0.1", "", "", ""), numbers(dialog))
        coin.answerRates()
        settle()
        assertEquals(listOf("0.1", "4000", "2", "8000.00"), numbers(dialog))
        val found = "Стоимость по цене BTC на 20-05-2026: закрытие дня по UTC. Её можно исправить."
        assertEquals(found, valueNote(dialog))
        paste(dialog, DATE, "20-05-20")
        assertEquals("Стоимость посчитается, когда будет указана дата обмена.", valueNote(dialog))
    }

    /** With no price of the coins given on the day, the user types their value, or the coins received give it. */
    @Test fun aPriceOfTheCoinsGivenNotFoundIsSaid() {
        coin.closes.remove("$COIN 2026-05-20")
        coin.closes["ethereum 2026-05-20"] = 4_000.0
        val dialog = open()
        choose(dialog, "Выбрать монету, которую получаете", "ethereum")
        paste(dialog, DATE, "20-05-2026")
        coin.answerRates()
        settle()
        val unknown = "Не удалось узнать цену BTC на 20-05-2026. Укажите сами, сколько отдано."
        assertEquals(unknown, valueNote(dialog))
        paste(dialog, GIVEN, "0.1")
        val failed = "Не удалось узнать цену BTC на 20-05-2026. Укажите стоимость сами."
        assertEquals(failed, valueNote(dialog))
        assertEquals(listOf("0.1", "4000", "", ""), numbers(dialog))
        paste(dialog, RECEIVED, "2")
        assertEquals("The coins received at their price", listOf("0.1", "4000", "2", "8000.00"), numbers(dialog))
        paste(dialog, GIVEN, "")
        assertEquals(unknown, valueNote(dialog))
        assertEquals(listOf("", "4000", "2", "8000.00"), numbers(dialog))
    }
}
