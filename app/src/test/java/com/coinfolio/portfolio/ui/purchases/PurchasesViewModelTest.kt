package com.coinfolio.portfolio.ui.purchases

import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.domain.Deal
import com.coinfolio.portfolio.domain.DisplayLedger
import com.coinfolio.portfolio.domain.Portfolio
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The purchases' rows, ordered and formatted without the activity; a row said as the screen says it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PurchasesViewModelTest {
    private val buys = listOf(
        Portfolio.Purchase("b", "bitcoin", .5, 40000.0, "2024-01-10", 20100.0),
        Portfolio.Purchase("a", "bitcoin", .25, 60000.0, "2024-03-05", 15050.0),
        Portfolio.Purchase("c", "ethereum", 4.0, 2500.0, "2024-01-10", 10020.0),
    )
    private val symbols = mapOf("bitcoin" to "BTC", "ethereum" to "ETH")

    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun format() { AppLanguage.use(false); Formats.rounded = false; Formats.currency = "USD" }

    @After fun russian() = AppLanguage.use(false)

    @Test fun newestFirstThenTiesById() {
        val lines = PurchasesViewModel.lines(buys, symbols, hidden = false, newestFirst = true)
        assertEquals(listOf("a", "b", "c"), lines.map { it.purchase.id })
        val oldest = PurchasesViewModel.lines(buys, symbols, hidden = false, newestFirst = false)
        assertEquals(listOf("b", "c", "a"), oldest.map { it.purchase.id })
    }

    @Test fun linesAreFormattedAndHiddenOnRequest() {
        val line = PurchasesViewModel.lines(buys, symbols, hidden = false, newestFirst = true).first()
        assertEquals("BTC", line.symbol)
        assertEquals(Formats.money(60000.0), line.price)
        assertEquals(Formats.money(15050.0), line.invested)
        assertEquals(Formats.quantity(.25), line.quantity)
        assertEquals(Portfolio.displayDate("2024-03-05"), line.date)
        assertEquals("BTC, ${line.date}. Цена ${line.price}. Количество ${line.quantity}. " +
            "Фактически инвестировано ${line.invested}. Действия с покупкой", line.description(app))
        val hidden = PurchasesViewModel.lines(buys, symbols, hidden = true, newestFirst = true).first()
        assertEquals(listOf("••••", "••••", "••••"), listOf(hidden.price, hidden.quantity, hidden.invested))
        assertEquals("BTC", hidden.symbol)
    }

    /**
     * A purchase paid in another currency shows its price and what was paid in that currency, as typed, whatever the
     * display currency; a purchase in dollars is shown as before.
     */
    @Test fun aPurchasePaidInAnotherCurrencyShowsItsOwnCurrency() {
        val deals = buys + listOf(
            Portfolio.Purchase("d", "bitcoin", .1, "2026-03-15", Deal("EUR", 48000.0, 4810.0, 1.25)),
            Portfolio.Purchase("g", "ethereum", 2.0, "2026-03-16", Deal("GBP", 2000.0, 4004.5, 1.3)),
        )
        val lines = PurchasesViewModel.lines(deals, symbols, hidden = false, newestFirst = true)
        assertEquals(listOf("g", "d", "a", "b", "c"), lines.map { it.purchase.id })
        val (g, d, a) = lines
        assertEquals(listOf("€48\u202F000,00", "0,1", "€4\u202F810,00"), listOf(d.price, d.quantity, d.invested))
        assertEquals(listOf("2\u202F000,00 GBP", "2", "4\u202F004,50 GBP"), listOf(g.price, g.quantity, g.invested))
        assertEquals(listOf("$60\u202F000,00", "$15\u202F050,00"), listOf(a.price, a.invested))
        assertEquals("BTC, 15-03-2026. Цена €48\u202F000,00. Количество 0,1. " +
            "Фактически инвестировано €4\u202F810,00. Действия с покупкой", d.description(app))
        Formats.rates = mapOf("RUB" to 90.0)
        try {
            Formats.currency = "RUB"
            val inRoubles = PurchasesViewModel.lines(deals, symbols, hidden = false, newestFirst = true)
            assertEquals(listOf(g.price, g.invested, d.price, d.invested),
                listOf(inRoubles[0].price, inRoubles[0].invested, inRoubles[1].price, inRoubles[1].invested))
            assertEquals("5\u202F400\u202F000,00 ₽", inRoubles[2].price)
        } finally { Formats.currency = "USD"; Formats.rates = emptyMap() }
        val hidden = PurchasesViewModel.lines(deals, symbols, hidden = true, newestFirst = true)
        for (line in hidden.take(2)) {
            assertEquals(listOf("••••", "••••", "••••"), listOf(line.price, line.quantity, line.invested))
        }
    }

    /**
     * In euros each row says its purchase at the rate of its day (DisplayLedger), a purchase paid in another currency
     * as typed; the rows keep the stored purchases, for editing, in the order of their dates. Today 0.9 euro for a
     * dollar; 0.92 on 10 January, 0.91 on 5 March.
     */
    @Test fun eachRowSaysItsPurchaseAtTheRateOfItsDay() {
        val deals = buys + Portfolio.Purchase("g", "ethereum", 2.0, "2024-02-16", Deal("GBP", 2000.0, 4004.5, 1.3))
        val days = mapOf(
            LocalDate.of(2024, 1, 10) to .92, LocalDate.of(2024, 3, 5) to .91, LocalDate.of(2024, 2, 16) to .5,
        )
        val display = DisplayLedger.Display("EUR", .9, LocalDate.of(2024, 6, 1)) { days[it] }
        val shown = DisplayLedger.of(deals, emptyList(), display).purchases
        Formats.rates = mapOf("EUR" to .9)
        try {
            Formats.currency = "EUR"
            val lines = PurchasesViewModel.lines(deals, symbols, hidden = false, newestFirst = true, shown = shown)
            assertEquals(listOf("a", "g", "b", "c"), lines.map { it.purchase.id })
            for ((line, stored) in lines.zip(listOf(deals[1], deals[3], deals[0], deals[2]))) {
                assertSame(stored, line.purchase)
            }
            val a = lines[0]
            val g = lines[1]
            val b = lines[2]
            val c = lines[3]
            assertEquals(listOf("€54\u202F600,00", "€13\u202F695,50"), listOf(a.price, a.invested))
            assertEquals(listOf("2\u202F000,00 GBP", "4\u202F004,50 GBP"), listOf(g.price, g.invested))
            assertEquals(listOf("€36\u202F800,00", "€18\u202F492,00"), listOf(b.price, b.invested))
            assertEquals(listOf("€2\u202F300,00", "€9\u202F218,40"), listOf(c.price, c.invested))
            val model = PurchasesViewModel(SavedStateHandle())
            model.show(deals, symbols, hidden = false, ready = true, shown = shown)
            assertEquals(lines, model.state.value.lines)
            model.setNewestFirst(false)
            assertEquals("€36\u202F800,00", model.state.value.lines.first().price)
            val hidden = PurchasesViewModel.lines(deals, symbols, hidden = true, newestFirst = true, shown = shown)
            assertTrue(hidden.all { listOf(it.price, it.quantity, it.invested) == listOf("••••", "••••", "••••") })
        } finally { Formats.currency = "USD"; Formats.rates = emptyMap() }
    }

    @Test fun inEnglishARowIsSaidInEnglish() {
        AppLanguage.use(true)
        val line = PurchasesViewModel.lines(buys, symbols, hidden = false, newestFirst = true).first()
        assertEquals("BTC, ${line.date}. Price ${line.price}. Quantity ${line.quantity}. " +
            "Actually invested ${line.invested}. Purchase actions", line.description(app))
    }

    @Test fun orderAndPositionLiveInSavedState() {
        val saved = SavedStateHandle()
        val model = PurchasesViewModel(saved)
        assertTrue(model.newestFirst)
        model.show(buys, symbols, hidden = false, ready = true)
        model.setNewestFirst(false)
        assertEquals(listOf("b", "c", "a"), model.state.value.lines.map { it.purchase.id })
        model.listPosition = intArrayOf(5, 12)
        // A new ViewModel on the same saved state (process death) keeps both.
        val restored = PurchasesViewModel(saved)
        assertFalse(restored.newestFirst)
        assertEquals(listOf(5, 12), restored.listPosition.toList())
        assertFalse(restored.state.value.ready)
    }
}
