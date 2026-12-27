package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.CoinForms.Companion.COIN
import com.coinfolio.portfolio.domain.Deal
import com.coinfolio.portfolio.domain.Portfolio
import java.time.Duration
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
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
 * The rate of a purchase in another currency on the purchase form (PurchaseRate): CoinGecko's rate of the currency on
 * the purchase date is filled in (six significant digits), asked for again when the currency or the date changes,
 * and the line under the rate says it is being looked up, whose rate it is and for which day, or why there is none.
 * A rate typed over stays, as does the rate of a deal saved before, until «Подставить курс CoinGecko» asks for
 * CoinGecko's again; another currency chosen asks for it too. An answer for a currency or a day no longer on the form
 * is dropped. A rate followed is asked for again when the form opens again after a recreation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class PurchaseRateFormTest {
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

    /** What the fields hold: the date, the price, the coins, what was paid and, for another currency, the rate. */
    private fun typed(dialog: Dialog): List<String> = UiDates.fields(dialog.window!!.decorView).map { it.text }

    private fun texts(dialog: Dialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    /** What the line under the rate says: the text after the rate's label and its field. */
    private fun note(dialog: Dialog): String = texts(dialog).singleOrNull { text -> NOTES.any { text.startsWith(it) } }
        .orEmpty()

    /** Taps what a screen reader calls [named]: a label, a button, an icon. */
    private fun press(dialog: Dialog, named: String) {
        assertTrue("«$named» is tapped", UiNodes.find(dialog.window!!.decorView, named)!!.click())
        settle()
    }

    /** Puts [value] in the field [at] in place of what is there, as pasted; the form drawn after it. */
    private fun paste(dialog: Dialog, at: Int, value: String) {
        UiDates.fields(dialog.window!!.decorView)[at].type(value)
        settle()
    }

    /** Chooses [code] in the list of the currencies opened from the form [dialog] by «Выбрать валюту сделки». */
    private fun choose(dialog: Dialog, code: String, open: String = CHOOSE) {
        press(dialog, open)
        val list = shown(ShadowDialog.getLatestDialog())
        assertNotSame("The list opens over the form", dialog, list)
        val at = UiDialogs.items(list).indexOfFirst { it.startsWith("$code — ") }
        assertTrue("$code is in the list", at >= 0)
        assertTrue("$code is tapped", UiDialogs.choose(list, at))
        settle()
    }

    /** CoinGecko answers the rates asked for so far, and the form shows what it heard. */
    private fun answer() {
        coin.answerRates()
        settle()
    }

    /** A new purchase on 15 March 2026 in [code], its rate asked for; returns its form. */
    private fun newIn(code: String): Dialog {
        val dialog = open()
        paste(dialog, DATE, "15-03-2026")
        choose(dialog, code)
        return dialog
    }

    @Test fun theRateOfTheCurrencyOnThePurchaseDateIsFilledInAndSaysWhose() {
        coin.rates["EUR 2026-03-15"] = 1.0852361482437617
        val dialog = newIn("EUR")
        assertEquals("Ищем курс EUR на 15-03-2026 в CoinGecko…", note(dialog))
        assertEquals("Empty until CoinGecko answers", "", typed(dialog)[RATE])
        answer()
        assertEquals(listOf("EUR 2026-03-15"), coin.ratesAsked)
        assertEquals("Six significant digits", "1.08524", typed(dialog)[RATE])
        assertEquals("Курс CoinGecko на 15-03-2026, 00:00 UTC. Его можно исправить.", note(dialog))
        paste(dialog, PRICE, "50000")
        paste(dialog, COINS, "0.1")
        assertTrue(texts(dialog).toString(), texts(dialog).any { it.endsWith("В долларах по курсу: $5 426,20") })
        press(dialog, ADD)
        val deal = coin.purchases.single().deal!!
        assertEquals(listOf<Any>("EUR", 50_000.0, 5_000.0, 1.08524), terms(deal))
    }

    /**
     * CoinGecko answers in the order asked: the rate of the 15th, asked first, comes before the answer for the 16th
     * (there is none), after the date was changed; it must not stay in the field.
     */
    @Test fun anotherDayOrCurrencyIsAskedForAndAnAnswerComingTooLateIsDropped() {
        coin.rates["EUR 2026-03-15"] = 1.25
        coin.rates["GBP 2026-03-16"] = 1.5
        val dialog = newIn("EUR")
        paste(dialog, DATE, "16-03-2026")
        assertEquals("Ищем курс EUR на 16-03-2026 в CoinGecko…", note(dialog))
        answer()
        assertEquals(listOf("EUR 2026-03-15", "EUR 2026-03-16"), coin.ratesAsked)
        assertEquals("The rate of the 15th comes too late", "", typed(dialog)[RATE])
        assertEquals("У CoinGecko нет курса EUR на эту дату. Укажите курс сами.", note(dialog))
        choose(dialog, "GBP")
        assertEquals("Ищем курс GBP на 16-03-2026 в CoinGecko…", note(dialog))
        answer()
        assertEquals("1.5", typed(dialog)[RATE])
        assertEquals("Курс CoinGecko на 16-03-2026, 00:00 UTC. Его можно исправить.", note(dialog))
        choose(dialog, "USD")
        assertEquals("No rate in USD", 4, typed(dialog).size)
        assertEquals("", note(dialog))
    }

    @Test fun aRateTypedOverStaysUntilCoinGeckosIsAskedForAgain() {
        coin.rates["EUR 2026-03-15"] = 1.25
        coin.rates["EUR 2026-03-16"] = 1.3
        val dialog = newIn("EUR")
        answer()
        paste(dialog, RATE, "1.2")
        assertEquals("Курс введён вручную.", note(dialog))
        paste(dialog, DATE, "16-03-2026")
        answer()
        assertEquals("Not asked for again", listOf("EUR 2026-03-15"), coin.ratesAsked)
        assertEquals("1.2", typed(dialog)[RATE])
        assertEquals("Курс введён вручную.", note(dialog))
        press(dialog, FETCH)
        assertEquals("Ищем курс EUR на 16-03-2026 в CoinGecko…", note(dialog))
        answer()
        assertEquals("1.3", typed(dialog)[RATE])
        assertEquals("Курс CoinGecko на 16-03-2026, 00:00 UTC. Его можно исправить.", note(dialog))
        paste(dialog, PRICE, "50000")
        paste(dialog, COINS, "0.1")
        press(dialog, ADD)
        assertEquals(1.3, coin.purchases.single().deal!!.usdRate, 0.0)
    }

    @Test fun withoutCoinGeckosRateItSaysWhyAndTheRateIsTyped() {
        val dialog = newIn("ILS")
        answer()
        assertEquals("У CoinGecko нет курса ILS на эту дату. Укажите курс сами.", note(dialog))
        assertEquals("", typed(dialog)[RATE])
        paste(dialog, PRICE, "250000")
        paste(dialog, COINS, "0.1")
        paste(dialog, RATE, "0.27")
        assertEquals("Курс введён вручную.", note(dialog))
        press(dialog, ADD)
        assertEquals(0.27, coin.purchases.single().deal!!.usdRate, 0.0)
    }

    @Test fun aSavedDealKeepsItsRateUntilCoinGeckosIsAskedFor() {
        coin.rates["EUR 2026-03-15"] = 1.2
        val dialog = open(IN_EUROS)
        answer()
        assertTrue("Nothing asked", coin.ratesAsked.isEmpty())
        assertEquals("1.25", typed(dialog)[RATE])
        assertEquals("Курс сохранён с покупкой.", note(dialog))
        press(dialog, FETCH)
        answer()
        assertEquals(listOf("EUR 2026-03-15"), coin.ratesAsked)
        assertEquals("1.2", typed(dialog)[RATE])
        press(dialog, SAVE)
        assertEquals(listOf<Any>("EUR", 48_000.0, 4_810.0, 1.2), terms(coin.purchases.single().deal!!))
    }

    @Test fun withoutADateTheRateWaitsForIt() {
        coin.rates["EUR 2026-03-15"] = 1.25
        val dialog = open()
        choose(dialog, "EUR")
        paste(dialog, DATE, "")
        assertEquals("Курс подставится, когда будет указана дата покупки.", note(dialog))
        answer()
        assertEquals("Today's rate was asked for", listOf("EUR ${LocalDate.now()}"), coin.ratesAsked)
        assertEquals("Its answer comes too late", "", typed(dialog)[RATE])
        assertEquals("Курс подставится, когда будет указана дата покупки.", note(dialog))
        paste(dialog, DATE, "15-03-2026")
        answer()
        assertEquals("1.25", typed(dialog)[RATE])
    }

    /**
     * The activity recreated with the form on screen (see PurchaseDealFormTest): a rate CoinGecko filled in is asked
     * for again, one typed over is not.
     */
    @Test fun aRateFollowedIsAskedForAgainAfterARecreationOneTypedIsNot() {
        coin.rates["EUR 2026-03-15"] = 1.25
        val dialog = newIn("EUR")
        answer()
        var again = recreated(dialog)
        assertEquals("Ищем курс EUR на 15-03-2026 в CoinGecko…", note(again))
        answer()
        assertEquals(listOf("EUR 2026-03-15"), coin.ratesAsked)
        assertEquals("1.25", typed(again)[RATE])
        paste(again, RATE, "1.2")
        again = recreated(again)
        answer()
        assertTrue("Not asked", coin.ratesAsked.isEmpty())
        assertEquals("1.2", typed(again)[RATE])
        assertEquals("Курс введён вручную.", note(again))
    }

    /** The form [dialog] after a recreation of the activity: CoinGecko has the same rates for the new forms. */
    private fun recreated(dialog: Dialog): Dialog {
        val state = parcelled(Bundle().also { coin.memory.save(it) })
        val rates = coin.rates.toMap()
        coin.dismissAll()
        coin = CoinForms(activity)
        coin.rates += rates
        coin.memory.restore(state)
        coin.reopen()
        return shown(ShadowDialog.getLatestDialog()).also { assertNotSame(dialog, it) }
    }

    @Test fun inEnglishTheRateSaysWhoseItIsToo() {
        AppLanguage.use(true)
        coin.rates["EUR 2026-03-15"] = 1.25
        val dialog = open()
        paste(dialog, DATE, "15-03-2026")
        choose(dialog, "EUR", "Choose deal currency")
        assertEquals("Looking up the EUR rate for 15-03-2026 on CoinGecko…", note(dialog))
        answer()
        assertEquals("CoinGecko rate for 15-03-2026, 00:00 UTC. You can correct it.", note(dialog))
        paste(dialog, RATE, "1.2")
        assertEquals("Rate entered by hand.", note(dialog))
        assertTrue(UiNodes.find(dialog.window!!.decorView, "Fill in the CoinGecko rate") != null)
    }

    @Test fun aRateFilledInHasSixSignificantDigits() {
        assertEquals("1.08524", PurchaseRate.digits(1.0852361482437617))
        assertEquals("0.00667891", PurchaseRate.digits(0.006678912345))
        assertEquals("1.25", PurchaseRate.digits(1.25))
        assertEquals("3", PurchaseRate.digits(3.0))
        assertEquals("1234.57", PurchaseRate.digits(1234.5678))
        assertFalse("No exponent", PurchaseRate.digits(0.0000123456789).contains("E"))
    }

    /** What [deal] holds: its currency, price, amount and rate. */
    private fun terms(deal: Deal): List<Any> = listOf(deal.currency, deal.price, deal.amount, deal.usdRate)

    private companion object {
        const val DATE = 0
        const val PRICE = 1
        const val COINS = 2
        const val RATE = 4

        const val CHOOSE = "Выбрать валюту сделки"
        const val FETCH = "Подставить курс CoinGecko"
        const val ADD = "✓  Добавить"
        const val SAVE = "✓  Сохранить"

        /** How the line under the rate starts, in Russian and English. */
        val NOTES = listOf(
            "Ищем курс", "Курс CoinGecko", "Курс введён", "Курс сохранён", "Курс подставится", "У CoinGecko нет",
            "Не удалось", "Looking up", "CoinGecko rate", "Rate entered", "Rate saved",
        )

        /** A purchase written before in euros: 0.1 BTC on 15 March 2026 at €48,000, €4,810 paid, $1.25 a euro. */
        val IN_EUROS = Portfolio.Purchase("buy2", COIN, 0.1, "2026-03-15", Deal("EUR", 48_000.0, 4_810.0, 1.25))

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
    }
}
