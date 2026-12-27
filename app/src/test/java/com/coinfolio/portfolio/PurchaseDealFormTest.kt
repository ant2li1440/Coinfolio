package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.telephony.TelephonyManager
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.CoinForms.Companion.COIN
import com.coinfolio.portfolio.domain.Deal
import com.coinfolio.portfolio.domain.Portfolio
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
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
 * The purchase form (PurchaseForm.showPurchaseFor) for a purchase paid in a currency other than USD.
 * «Валюта сделки» comes under the date, USD at first; «Выбрать валюту сделки» (or a tap on its row) opens the list of
 * the 45 currencies, USD first, then the others by code, each with its name. With another currency chosen, the price
 * and what was paid are in it and their labels say so, and the row of the rate comes (USD for one unit of the currency
 * on the purchase date); the line under the rows says the sums in that currency and, once a rate is typed, what was
 * paid in US dollars. «✓  Добавить» writes the purchase as a deal, which the ledger counts in USD at its rate; without
 * a rate it says what to type and writes nothing. A saved deal opens in its currency at its own figures and is written
 * as a deal again; chosen back to USD, it is written in USD. The currency chosen and the rate stay across a recreation
 * of the activity. Here CoinGecko never answers, so the rate is the one typed (PurchaseRateFormTest has the rate it
 * fills in).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class PurchaseDealFormTest {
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
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the form's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Opens the form of [existing] (null: a new purchase of Bitcoin) on a phone in a hand; returns it once shown. */
    private fun open(existing: Portfolio.Purchase? = null): Dialog {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        coin.purchase(existing)
        return shown(ShadowDialog.getLatestDialog())
    }

    /** [dialog], its window drawn after each layout as on a device ([WindowFrames]), once it is shown. */
    private fun shown(dialog: Dialog): Dialog {
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        return dialog
    }

    /** The text fields: the date, the price, the coins, what was paid and, for a currency other than USD, the rate. */
    private fun fields(dialog: Dialog): List<UiFields.Field> = UiDates.fields(dialog.window!!.decorView)

    private fun typed(dialog: Dialog): List<String> = fields(dialog).map { it.text }

    private fun texts(dialog: Dialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    /** What the form says under its rows: the sums; empty before the price and the coins are typed. */
    private fun sum(dialog: Dialog): String = texts(dialog).singleOrNull { text -> SUMS.any { text.startsWith(it) } }
        .orEmpty()

    /** The line above the form's buttons that says what is wrong: empty when nothing is. */
    private fun error(dialog: Dialog): String =
        texts(dialog).let { it[it.indexOf("Отмена") - 1] }.takeIf { it != FOLLOW }.orEmpty()

    /** Taps what a screen reader calls [named]: a label, a button, an icon. */
    private fun press(dialog: Dialog, named: String) {
        assertTrue("«$named» is tapped", UiNodes.find(dialog.window!!.decorView, named)!!.click())
        settle()
    }

    /** Puts [value] in the field [at] in place of what is there, as pasted; the form drawn after it. */
    private fun paste(dialog: Dialog, at: Int, value: String) {
        fields(dialog)[at].type(value)
        settle()
    }

    /** A finger's tap on the form [dialog] in the middle of the text [label] (a row's label). */
    private fun touch(dialog: Dialog, label: String) {
        val root = dialog.window!!.decorView
        val bounds = UiNodes.texts(root).single { it.value == label }.bounds
        val origin = IntArray(2).also { root.getLocationOnScreen(it) }
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val x = bounds.exactCenterX() - origin[0]
            val event = MotionEvent.obtain(time, time, action, x, bounds.exactCenterY() - origin[1], 0)
            root.dispatchTouchEvent(event)
            event.recycle()
        }
        settle()
    }

    /** Opens the list of the currencies from the form [dialog] ([open]: «Выбрать валюту сделки»); returns the list. */
    private fun currencies(dialog: Dialog, open: () -> Unit = { press(dialog, CHOOSE) }): Dialog {
        open()
        val list = ShadowDialog.getLatestDialog()
        assertNotSame("The list opens over the form", dialog, list)
        return shown(list)
    }

    /** Chooses [code] in the list of the currencies opened from the form [dialog]. */
    private fun choose(dialog: Dialog, code: String) {
        val list = currencies(dialog)
        val at = UiDialogs.items(list).indexOfFirst { it.startsWith("$code — ") }
        assertTrue("$code is in the list", at >= 0)
        assertTrue("$code is tapped", UiDialogs.choose(list, at))
        settle()
        assertFalse("The list closes", list.isShowing)
        assertTrue("The form stays", dialog.isShowing)
    }

    /** What [deal] holds: its currency, price, amount and rate. */
    private fun terms(deal: Deal): List<Any> = listOf(deal.currency, deal.price, deal.amount, deal.usdRate)

    @Test fun usdAtFirstAndTheListHasEveryCurrencyUsdFirst() {
        val dialog = open()
        val said = listOf("Валюта сделки", "USD", "Цена за 1 BTC (USD)", "Вложено с комиссией (USD)")
        assertTrue(texts(dialog).toString(), texts(dialog).containsAll(said))
        assertEquals("No rate in USD", 4, fields(dialog).size)
        assertFalse("No rate's label", texts(dialog).any { it.startsWith("Курс") })
        val list = currencies(dialog)
        assertEquals("Валюта сделки", UiDialogs.title(list))
        val rows = UiDialogs.items(list)
        assertEquals("USD and 44 more", 45, rows.size)
        assertEquals("USD — доллар США", rows.first())
        assertEquals("USD is checked", 0, UiDialogs.chosen(list))
        assertEquals("Then the others by code", Deal.CURRENCIES, rows.drop(1).map { it.substringBefore(" — ") })
        assertTrue(rows.toString(), rows.containsAll(listOf("EUR — евро", "ILS — новый израильский шекель")))
        assertTrue("«Отмена» closes the list", UiDialogs.negative(list).press())
        settle()
        assertFalse(list.isShowing)
        assertTrue("The form stays, in USD", dialog.isShowing && fields(dialog).size == 4)
        assertTrue("Nothing is written", coin.purchases.isEmpty())
    }

    @Test fun aPurchaseInEurosIsTypedAndWrittenAsADealAtItsRate() {
        val dialog = open()
        paste(dialog, DATE, "20-05-2026")
        choose(dialog, "EUR")
        val said = listOf("EUR", "Цена за 1 BTC (EUR)", "Вложено с комиссией (EUR)", "Курс: 1 EUR в USD")
        assertTrue(texts(dialog).toString(), texts(dialog).containsAll(said))
        assertEquals("The rate's row comes, empty", listOf("20-05-2026", "", "", "", ""), typed(dialog))
        paste(dialog, PRICE, "50000")
        paste(dialog, COINS, "0.1")
        assertEquals("What was paid follows the price times the coins", "5000.0", typed(dialog)[PAID])
        assertEquals("Цена × количество: €5 000,00\nРазница с вложенной суммой: €0,00", sum(dialog))
        paste(dialog, PAID, "5010")
        paste(dialog, RATE, "1.25")
        assertEquals(
            "Цена × количество: €5 000,00\nРазница с вложенной суммой: €10,00\nВ долларах по курсу: $6 262,50",
            sum(dialog),
        )
        press(dialog, ADD)
        val written = coin.purchases.single()
        val deal = written.deal!!
        assertEquals(listOf<Any>("EUR", 50_000.0, 5_010.0, 1.25), terms(deal))
        assertEquals(
            "Counted in USD at the rate",
            listOf<Any>(COIN, 0.1, 62_500.0, 6_262.5, "2026-05-20"),
            listOf(written.coin, written.quantity, written.price, written.invested, written.date),
        )
        assertFalse("The form closes", dialog.isShowing)
    }

    @Test fun withoutARateItSaysWhatToTypeAndWritesNothing() {
        val dialog = open()
        choose(dialog, "ILS")
        paste(dialog, PRICE, "250000")
        paste(dialog, COINS, "0.1")
        assertEquals(
            "No rate: the sums in shekels alone",
            "Цена × количество: 25 000,00 ILS\nРазница с вложенной суммой: 0,00 ILS",
            sum(dialog),
        )
        press(dialog, ADD)
        assertEquals("Укажите курс: сколько долларов стоил 1 ILS в день покупки.", error(dialog))
        paste(dialog, RATE, "0")
        press(dialog, ADD)
        assertEquals(Texts.get(activity, R.string.deal_rate_range), error(dialog))
        assertTrue("The form stays open", dialog.isShowing)
        assertTrue("Nothing is written", coin.purchases.isEmpty())
        paste(dialog, RATE, "0.27")
        press(dialog, ADD)
        assertEquals(listOf<Any>("ILS", 0.27), coin.purchases.single().deal!!.let { listOf(it.currency, it.usdRate) })
    }

    @Test fun aSavedDealOpensInItsCurrencyAtItsFiguresAndIsWrittenAsADealAgain() {
        val dialog = open(IN_EUROS)
        val said = listOf("EUR", "Цена за 1 BTC (EUR)", "Вложено с комиссией (EUR)", "Курс: 1 EUR в USD")
        assertTrue(texts(dialog).toString(), texts(dialog).containsAll(said))
        assertEquals(listOf("15-03-2026", "48000.0", "0.1", "4810.0", "1.25"), typed(dialog))
        assertEquals(
            "Цена × количество: €4 800,00\nРазница с вложенной суммой: €10,00\nВ долларах по курсу: $6 012,50",
            sum(dialog),
        )
        paste(dialog, COINS, "0.2")
        assertEquals("What was paid stays as it was saved", "4810.0", typed(dialog)[PAID])
        paste(dialog, PAID, "9610")
        press(dialog, SAVE)
        val written = coin.purchases.single()
        val deal = written.deal!!
        assertEquals("buy2", written.id)
        assertEquals(listOf<Any>("EUR", 48_000.0, 9_610.0, 1.25), terms(deal))
        assertEquals(listOf(0.2, 60_000.0, 12_012.5), listOf(written.quantity, written.price, written.invested))
    }

    @Test fun aDealChosenBackToUsdIsWrittenInUsd() {
        val dialog = open(IN_EUROS)
        val list = currencies(dialog) { touch(dialog, "Валюта сделки") }
        val checked = UiDialogs.items(list)[UiDialogs.chosen(list)]
        assertEquals("A tap on the row opens the list, EUR checked", "EUR — евро", checked)
        assertTrue(UiDialogs.choose(list, 0))
        settle()
        assertEquals("The rate's row goes", listOf("15-03-2026", "48000.0", "0.1", "4810.0"), typed(dialog))
        val said = listOf("USD", "Цена за 1 BTC (USD)", "Вложено с комиссией (USD)")
        assertTrue(texts(dialog).toString(), texts(dialog).containsAll(said))
        assertEquals("Цена × количество: $4 800,00\nРазница с вложенной суммой: $10,00", sum(dialog))
        press(dialog, SAVE)
        val written = coin.purchases.single()
        assertNull("No deal", written.deal)
        assertEquals(listOf(0.1, 48_000.0, 4_810.0), listOf(written.quantity, written.price, written.invested))
    }

    /**
     * The activity recreated with the form on screen: what it kept, written out and read back as after the death of
     * its process, reaches forms made anew, which open the form again in the currency chosen, with the rate typed.
     */
    @Test fun theCurrencyChosenAndTheRateStayAcrossARecreation() {
        val dialog = open()
        choose(dialog, "GBP")
        paste(dialog, PRICE, "40000")
        paste(dialog, COINS, "0.1")
        paste(dialog, RATE, "1.3")
        val state = parcelled(Bundle().also { coin.memory.save(it) })
        coin.dismissAll()
        coin = CoinForms(activity)
        coin.memory.restore(state)
        coin.reopen()
        val again = shown(ShadowDialog.getLatestDialog())
        assertNotSame(dialog, again)
        assertTrue(texts(again).toString(), texts(again).containsAll(listOf("GBP", "Курс: 1 GBP в USD")))
        assertEquals(listOf("4000.0", "1.3"), typed(again).drop(PAID))
        press(again, ADD)
        val deal = coin.purchases.single().deal!!
        assertEquals(listOf<Any>("GBP", 40_000.0, 4_000.0, 1.3), terms(deal))
    }

    @Test fun inEnglishTheFormSaysSoToo() {
        AppLanguage.use(true)
        val dialog = open()
        assertTrue(texts(dialog).toString(), texts(dialog).contains("Deal currency"))
        val list = currencies(dialog) { press(dialog, "Choose deal currency") }
        assertEquals("Deal currency", UiDialogs.title(list))
        assertEquals("USD — US Dollar", UiDialogs.items(list).first())
        assertTrue(UiDialogs.items(list).contains("EUR — Euro"))
        assertTrue(UiDialogs.choose(list, UiDialogs.items(list).indexOf("EUR — Euro")))
        settle()
        val said = listOf("Price per 1 BTC (EUR)", "Invested incl. fee (EUR)", "Rate: 1 EUR in USD")
        assertTrue(texts(dialog).toString(), texts(dialog).containsAll(said))
        paste(dialog, PRICE, "50000")
        paste(dialog, COINS, "0.1")
        paste(dialog, RATE, "1.25")
        assertEquals(
            "Price × quantity: €5,000.00\nDifference from invested amount: €0.00\nIn US dollars at the rate: $6,250.00",
            sum(dialog),
        )
        press(dialog, "✓  Add")
        assertTrue("Written", coin.purchases.single().deal != null)
    }

    /** No currency name for a code the platform does not know: the code alone. */
    @Test fun aCurrencyWithoutANameIsItsCode() {
        assertEquals("EUR — евро", PurchaseForm.currencyRow("EUR"))
        assertEquals("QQQ", PurchaseForm.currencyRow("QQQ"))
        assertEquals("USD first", listOf("USD") + Deal.CURRENCIES, PurchaseForm.currencies(null))
        assertEquals("then the local one", listOf("USD", "ILS", "AED"), PurchaseForm.currencies("ILS").take(3))
    }

    /** A phone with a SIM card of Germany: the euro comes second in the list, right after USD, and only there. */
    @Test fun theCurrencyOfTheCountryThePhoneIsInComesSecond() {
        shadowOf(activity.getSystemService(TelephonyManager::class.java)).setSimCountryIso("de")
        val rows = UiDialogs.items(currencies(open()))
        assertEquals(listOf("USD — доллар США", "EUR — евро", "AED — дирхам ОАЭ"), rows.take(3))
        assertEquals("Nothing more, nothing less", 45, rows.toSet().size)
    }

    private companion object {
        const val DATE = 0
        const val PRICE = 1
        const val COINS = 2
        const val PAID = 3
        const val RATE = 4

        /** The icon button that opens the list of the currencies. */
        const val CHOOSE = "Выбрать валюту сделки"
        const val ADD = "✓  Добавить"
        const val SAVE = "✓  Сохранить"

        /** The button that has what was paid follow the price times the coins again. */
        const val FOLLOW = "Подставить цену × количество"

        /** How the line under the rows starts, in Russian and English. */
        val SUMS = listOf("Цена × количество: ", "Price × quantity: ")

        /** A purchase written before in euros: 0.1 BTC on 15 March 2026 at €48,000, €4,810 paid, $1.25 a euro. */
        val IN_EUROS = Portfolio.Purchase("buy2", COIN, 0.1, "2026-03-15", Deal("EUR", 48_000.0, 4_810.0, 1.25))

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
    }
}
