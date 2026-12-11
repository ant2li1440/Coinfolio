package com.coinfolio.portfolio.ui.purchases

import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.domain.Portfolio
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
