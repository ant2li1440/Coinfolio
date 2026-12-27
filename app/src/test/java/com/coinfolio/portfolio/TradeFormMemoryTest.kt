package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.CoinForms.Companion.COIN
import com.coinfolio.portfolio.CoinForms.Companion.INCOME
import com.coinfolio.portfolio.CoinForms.Companion.SALE
import com.coinfolio.portfolio.domain.Portfolio
import java.time.Duration
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * The sale, income and swap forms survive a recreation of the activity and the death of its process (FormMemory), as
 * the purchase form does (FormMemoryTest): they open again with what was typed, a sum typed over stays typed over and
 * one that followed follows, an edited operation is written under its own id and is not opened again once deleted;
 * the swap keeps the coin chosen to receive. Bitcoin held at 0.5, quoted at $60,000 (CoinForms).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class TradeFormMemoryTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private var coin = CoinForms(activity)

    @Before fun russianInDollars() {
        AppLanguage.use(false)
        Formats.currency = "USD"
        Formats.rounded = false
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        coin.dismissAll()
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the form's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Opens a form with [show] on a phone in a hand; returns it once shown. */
    private fun open(show: CoinForms.() -> Unit): Dialog {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        coin.show()
        val dialog = ShadowDialog.getLatestDialog()
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        return dialog
    }

    /**
     * The activity recreated with the form on screen: what it kept, written out and read back as after the death of its
     * process, reaches forms made anew, whose portfolio holds [operations]; their form opens again. Returns its dialog,
     * or null if none opened.
     */
    private fun recreated(operations: List<Portfolio.BalanceOperation> = coin.ledgerOperations): Dialog? {
        val state = parcelled(Bundle().also { coin.memory.save(it) })
        val before = ShadowDialog.getLatestDialog()
        coin.dismissAll()
        val closes = coin.closes
        coin = CoinForms(activity).also {
            it.ledgerOperations += operations
            it.closes += closes
        }
        coin.memory.restore(state)
        coin.reopen()
        val dialog = ShadowDialog.getLatestDialog()?.takeIf { it !== before && it.isShowing } ?: return null
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        return dialog
    }

    private fun fields(dialog: Dialog): List<UiFields.Field> = UiDates.fields(dialog.window!!.decorView)

    private fun typed(dialog: Dialog): List<String> = fields(dialog).map { it.text }

    /** Puts [value] in the field [at] in place of what is there, as pasted; the form drawn after it. */
    private fun paste(dialog: Dialog, at: Int, value: String) {
        fields(dialog)[at].type(value)
        settle()
    }

    private fun texts(dialog: Dialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    /** Taps «Сохранить». */
    private fun save(dialog: Dialog) {
        assertTrue(UiDialogs.positive(dialog).press())
        settle()
    }

    /** What [o] holds. */
    private fun held(o: Portfolio.BalanceOperation): List<Any> =
        listOf(o.id, o.coin, o.type, o.quantity, o.price, o.proceeds, o.date, o.note)

    @Test fun aSaleOpensAgainAsTypedAndWhatWasReceivedStaysTypedOver() {
        val dialog = open { sale(null) }
        paste(dialog, DATE, "20-05-2026")
        paste(dialog, SOLD, "0.1")
        assertEquals("It follows the coins times the price", "6000.00", fields(dialog)[RECEIVED].text)
        paste(dialog, RECEIVED, "5990")
        paste(dialog, NOTE, "Binance")

        val again = checkNotNull(recreated()) { "The form opens again" }

        assertEquals("Продажа BTC", UiDialogs.title(again))
        assertEquals(listOf("20-05-2026", "0.1", "60000.0", "5990", "Binance"), typed(again))
        paste(again, SOLD, "0.2")
        assertEquals("Typed over before: it stays", "5990", fields(again)[RECEIVED].text)
        save(again)
        val written = coin.saved.single()
        val expected =
            Portfolio.BalanceOperation.sale(written.id, COIN, 0.2, 60_000.0, 5_990.0, "2026-05-20", "Binance")
        assertEquals(held(expected), held(written))
    }

    @Test fun whatWasReceivedThatFollowedFollowsAfterTheRecreation() {
        val dialog = open { sale(null) }
        paste(dialog, SOLD, "0.1")

        val again = checkNotNull(recreated())

        assertEquals("6000.00", fields(again)[RECEIVED].text)
        paste(again, SOLD, "0.2")
        assertEquals("It follows", "12000.00", fields(again)[RECEIVED].text)
    }

    @Test fun anEditedSaleOpensAgainForItselfAndNotOnceDeleted() {
        coin.ledgerOperations += SALE
        paste(open { sale(SALE) }, PRICE, "51000")

        val again = checkNotNull(recreated())

        assertEquals("Изменить продажу", UiDialogs.title(again))
        assertEquals(listOf("15-03-2026", "0.1", "51000", "4990.0", "Binance"), typed(again))
        save(again)
        assertEquals("Written under its own id", SALE.id, coin.saved.single().id)
        paste(open { sale(SALE) }, PRICE, "52000")
        assertNull("Deleted on another device: the form does not open", recreated(operations = emptyList()))
    }

    @Test fun anIncomeOpensAgainAsTypedAndAnEditedOneForItself() {
        val dialog = open { income(null) }
        paste(dialog, DATE, "20-05-2026")
        paste(dialog, 1, "0.02")
        paste(dialog, 3, "Earn")

        val again = checkNotNull(recreated())

        assertEquals("Начисление BTC", UiDialogs.title(again))
        assertEquals(listOf("20-05-2026", "0.02", "60000.0", "Earn"), typed(again))
        save(again)
        assertEquals(listOf<Any>(COIN, "income", 0.02, "2026-05-20", "Earn"),
            coin.saved.single().let { listOf(it.coin, it.type, it.quantity, it.date, it.note) })
        coin.ledgerOperations += INCOME
        paste(open { income(INCOME) }, 1, "0.03")
        val edited = checkNotNull(recreated())
        assertEquals("Изменить начисление", UiDialogs.title(edited))
        save(edited)
        assertEquals(listOf<Any>(INCOME.id, 0.03), coin.saved.single().let { listOf(it.id, it.quantity) })
    }

    @Test fun aSwapOpensAgainWithTheCoinChosenAndWhatWasTyped() {
        coin.closes["$COIN 2026-05-20"] = CoinForms.QUOTE
        val dialog = open { swap() }
        paste(dialog, DATE, "20-05-2026")
        coin.answerRates()
        settle()
        paste(dialog, GIVEN, "0.1")
        assertTrue(UiNodes.find(dialog.window!!.decorView, "Выбрать монету, которую получаете")!!.click())
        coin.pick("ethereum")
        settle()
        paste(dialog, GOT, "1.5")
        assertEquals("The value follows the coins given", "6000.00", fields(dialog)[VALUE].text)

        val again = checkNotNull(recreated())
        coin.answerRates()
        settle()

        assertEquals("Обмен BTC", UiDialogs.title(again))
        assertTrue(texts(again).toString(), texts(again).contains("Получаете: ETH"))
        assertEquals("With the deal's price", listOf("20-05-2026", "0.1", "4000", "1.5", "6000.00"), typed(again))
        paste(again, GIVEN, "0.2")
        assertEquals("It follows", "12000.00", fields(again)[VALUE].text)
        assertEquals("The coins typed stay, the price follows them", listOf("8000", "1.5"), typed(again).slice(2..3))
        save(again)
        val (bought, sold) = coin.swaps.single()
        assertEquals(listOf<Any>("ethereum", 1.5, 12_000.0, "2026-05-20"),
            listOf(bought.coin, bought.quantity, bought.invested, bought.date))
        assertEquals(listOf<Any>(COIN, 0.2, 12_000.0, "на ETH"),
            listOf(sold.coin, sold.soldQuantity(), sold.proceeds, sold.note))
    }

    @Test fun aSwapPriceTypedStaysTypedAndTheCoinsFollowIt() {
        val dialog = open { swap() }
        paste(dialog, GIVEN, "0.1")
        paste(dialog, SWAP_PRICE, "2000")
        assertEquals("6000 at 2000", "3", fields(dialog)[GOT].text)

        val again = checkNotNull(recreated())

        assertEquals(listOf(TODAY, "0.1", "2000", "3", "6000.00"), typed(again))
        assertTrue(texts(again).toString(), texts(again).contains("Цена введена вручную: количество считается по ней."))
        paste(again, GIVEN, "0.2")
        assertEquals("The price typed stays, the coins follow it", listOf("2000", "6"), typed(again).slice(2..3))
    }

    @Test fun aSwapValueTypedOverStaysTypedOver() {
        val dialog = open { swap() }
        paste(dialog, GIVEN, "0.1")
        paste(dialog, VALUE, "5900")

        val again = checkNotNull(recreated())

        assertFalse("No coin was chosen", texts(again).any { it.startsWith("Получаете: ") })
        paste(again, GIVEN, "0.2")
        assertEquals("5900", fields(again)[VALUE].text)
    }

    companion object {
        const val DATE = 0
        const val SOLD = 1
        const val PRICE = 2
        const val RECEIVED = 3
        const val NOTE = 4
        const val GIVEN = 1
        const val SWAP_PRICE = 2
        const val GOT = 3
        const val VALUE = 4
        val TODAY: String = Portfolio.displayDate(LocalDate.now().toString())
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
    }
}
