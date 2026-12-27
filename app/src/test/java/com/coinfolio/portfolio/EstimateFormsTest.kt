package com.coinfolio.portfolio

import android.app.DatePickerDialog
import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.Correction
import com.coinfolio.portfolio.data.ExchangeBooks
import com.coinfolio.portfolio.data.ExchangeCorrections
import com.coinfolio.portfolio.data.ExchangeHistories
import com.coinfolio.portfolio.data.ExchangeTrade
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.HeldRecords
import com.coinfolio.portfolio.data.TradeFill
import com.coinfolio.portfolio.data.TradePage
import com.coinfolio.portfolio.data.TradeSource
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * «Исправить оценку»: the form of an estimate among an exchange's records. It says what the app estimated; of coins
 * that came it takes the day they were bought (no later than the app saw them) and the price of one, of coins that
 * went the price alone; what it takes is kept on the phone, what it refuses keeps it open and is said; a corrected
 * estimate opens with what was said and can be given back to the app. The phone of the story: a Bybit, read for its
 * balances alone, first seen on 5 March 2026 with two ether, one of which was gone on 1 April.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class EstimateFormsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val shower = AccountDialogs(activity, kit, motion) { false }
    private var revealed = true
    private val forms = EstimateForms(activity, { kit.formLook() }, object : EstimateForms.Host {
        override fun question(): KitDialog.Builder = shower.question()
        override fun showForm(dialog: Dialog) = shower.showForm(dialog)
        override fun show(dialog: Dialog) = shower.show(dialog)
        override fun held(): HeldRecords = this@EstimateFormsTest.held()
        override fun symbol(coin: String) = if (coin == "ethereum") "ETH" else "BTC"
        override fun requireRevealed() = revealed
    })
    private val bybit = Exchanges.BYBIT

    @Before fun thePhoneOfTheStory() {
        AppLanguage.use(false)
        Formats.currency = "USD"
        Formats.rounded = false
        connect(bybit)
        sees(bybit, "2026-03-05", "ETH 2 at 3000")
        sees(bybit, "2026-04-01", "ETH 1 at 3100")
    }

    @After fun close() {
        shower.dismissAll()
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
        for (exchange in Exchanges.ALL) Exchanges.disconnect(activity, exchange)
        File(activity.filesDir, "exchange-history").deleteRecursively()
    }

    private fun connect(exchange: String) {
        activity.getSharedPreferences("coinfolio_exchange_keys_v1", Context.MODE_PRIVATE).edit()
            .putString(exchange, "fixture").commit()
        Exchanges.setBook(activity, exchange, null)
    }

    private fun at(day: String) =
        LocalDate.parse(day).atTime(NOON, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun sees(exchange: String, day: String, vararg held: String) {
        Exchanges.keep(activity, Exchanges.Snapshot(exchange, at(day), held.map {
            val words = it.split(' ')
            Exchanges.Balance(words[0], words[1].toDouble(), words.getOrNull(3)?.toDouble())
        }))
    }

    private fun held() = ExchangeBooks.held(activity, null, emptyList()).records

    /** The record of the two ether that came, and of the one that went. */
    private val came get() = held().purchases.single { it.coin == "ethereum" }.id
    private val went get() = held().operations.single { it.coin == "ethereum" }.id

    private fun kept() = ExchangeCorrections.of(activity, bybit)

    private fun shown() {
        shadowOf(android.os.Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
    }

    /** Where the corrections' new file is written first, a folder that is not empty: nothing can be written. */
    private fun inTheWayOfWriting(): File {
        val folder = File(activity.filesDir, "exchange-history/corrections-$bybit.json.new").apply { mkdirs() }
        File(folder, "kept").writeText("")
        return folder
    }

    private fun latest(): Dialog = requireNotNull(ShadowDialog.getLatestDialog())

    private fun view() = latest().window!!.decorView

    private fun fields() = UiDates.fields(view())

    /** How many of the open form's notes and lines say [text] (they are drawn by Compose). */
    private fun says(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().size

    private fun open(id: String): Dialog {
        forms.show(id)
        shown()
        return latest()
    }

    private fun save(form: Dialog) {
        UiDialogs.positive(form).press()
        shown()
    }

    private fun text(id: Int, vararg args: Any) = Texts.get(activity, id, *args)

    private val limit get() = text(R.string.estimate_date_limit, "05-03-2026")

    @Test fun theFormOfCoinsThatCameSaysWhatTheAppEstimatedAndStartsFromIt() {
        val form = open(came)

        assertEquals("Исправить оценку", UiDialogs.title(form))
        val note = "Bybit · 2 ETH. Приложение впервые увидело эти монеты 05-03-2026 и посчитало их купленными " +
            "в тот день по $3\u202f000,00."
        assertEquals(note, 1, says(note))
        assertEquals(listOf("05-03-2026", "3000"), fields().map { it.text })
        assertEquals("The rule of the day is said before anything is typed", 1, says(limit))
        assertEquals(1, says(text(R.string.estimate_kept_here)))
        assertEquals(1, says("Цена за 1 ETH, USD"))
        assertFalse("Nothing to give back yet", UiDialogs.neutral(form).shown)
    }

    @Test fun theDayAndThePriceTypedAreKeptAndTheFormCloses() {
        val id = came
        val form = open(id)
        fields()[DATE].type("10-05-2023")
        fields()[PRICE].type("1800")

        save(form)

        assertEquals(mapOf(id to Correction(1_800.0, "2023-05-10")), kept())
        assertFalse(form.isShowing)
        val bought = held().purchases.single { it.coin == "ethereum" }
        assertEquals("Counted as said", listOf("2023-05-10", 1_800.0, 3_600.0),
            listOf(bought.date, bought.price, bought.invested))
    }

    /** A price is written in its field as it would be typed: every digit of it, and no «.0» or exponent. */
    @Test fun aPriceIsWrittenInItsFieldAsItWouldBeTyped() {
        val id = came
        ExchangeCorrections.keep(activity, bybit, id, Correction(0.00000123))
        assertEquals("0.00000123", run { open(id); fields()[PRICE].text })
        shower.dismissAll()
        ExchangeCorrections.keep(activity, bybit, id, Correction(123_456_789.25))
        assertEquals("123456789.25", run { open(id); fields()[PRICE].text })
    }

    @Test fun aPriceAloneLeavesTheDayToTheEstimate() {
        val id = came
        val form = open(id)
        fields()[PRICE].type("2500.5")

        save(form)

        assertEquals(mapOf(id to Correction(2_500.5)), kept())
        assertEquals("2026-03-05", held().purchases.single { it.coin == "ethereum" }.date)
    }

    @Test fun aDayAfterTheCoinsWereSeenKeepsTheFormOpenAndSaysSo() {
        val form = open(came)
        fields()[DATE].type("06-03-2026")
        fields()[PRICE].type("1800")

        save(form)

        assertTrue(form.isShowing)
        assertEquals("What is wrong", 1, says(text(R.string.estimate_date_late, "05-03-2026")))
        assertEquals("And the rule, as before", 1, says(limit))
        assertEquals(emptyMap<String, Correction>(), kept())
    }

    @Test fun whatIsNoDayOrNoPriceKeepsTheFormOpenAndSaysSo() {
        val form = open(came)
        val wrong = listOf(
            Triple("31-02-2023", "1800", text(R.string.date_no_such_day)),
            Triple("10-05-20", "1800", text(R.string.date_form_display)),
            Triple("10-05-2023", "", text(R.string.estimate_price_wrong)),
            Triple("10-05-2023", ".", text(R.string.estimate_price_wrong)),
            Triple("10-05-2023", "10000000000000000", text(R.string.price_range)),
        )
        for ((day, price, said) in wrong) {
            fields()[DATE].type(day)
            fields()[PRICE].type(price)
            save(form)
            assertTrue("$day $price", form.isShowing)
            assertEquals("$day $price: $said", 1, says(said))
        }
        assertEquals(emptyMap<String, Correction>(), kept())
    }

    @Test fun aCorrectedEstimateOpensWithWhatWasSaidAndCanBeGivenBack() {
        val id = came
        ExchangeCorrections.keep(activity, bybit, id, Correction(1_800.0, "2023-05-10"))

        val form = open(id)

        assertEquals(listOf("10-05-2023", "1800"), fields().map { it.text })
        val note = "Bybit · 2 ETH. Приложение впервые увидело эти монеты 05-03-2026 и посчитало их купленными " +
            "в тот день по $3\u202f000,00."
        assertEquals("What the app estimated, not what was said", 1, says(note))
        assertEquals("The day the coins were seen is the limit still", 1, says(limit))
        val back = UiDialogs.neutral(form)
        assertTrue(back.shown)
        assertEquals("Вернуть оценку", back.text)

        back.press()
        shown()

        assertEquals(emptyMap<String, Correction>(), kept())
        assertFalse(form.isShowing)
        assertTrue("The app's estimate again", held().estimate(id))
    }

    @Test fun aCorrectionIsCorrectedAgainWithinTheSameLimit() {
        val id = came
        ExchangeCorrections.keep(activity, bybit, id, Correction(1_800.0, "2023-05-10"))
        val form = open(id)
        fields()[DATE].type("04-03-2026")
        fields()[PRICE].type("2900")

        save(form)

        assertEquals("Later than what was said, no later than the coins were seen",
            mapOf(id to Correction(2_900.0, "2026-03-04")), kept())
        assertFalse(form.isShowing)
    }

    @Test fun theFormOfCoinsThatWentTakesThePriceAlone() {
        val id = went
        val form = open(id)

        val note = "Bybit · 1 ETH. Приложение заметило 01-04-2026, что этих монет на бирже больше нет, и посчитало " +
            "их проданными в тот день по $3\u202f100,00."
        assertEquals(note, 1, says(note))
        assertEquals(listOf("3100"), fields().map { it.text })
        assertEquals("No day to say", 0, says(limit))
        fields().single().type("3300")

        save(form)

        assertEquals(mapOf(id to Correction(3_300.0)), kept())
        assertFalse(form.isShowing)
        val sold = held().operations.single()
        assertEquals(listOf("2026-04-01", 3_300.0, 3_300.0), listOf(sold.date, sold.price, sold.proceeds))
    }

    @Test fun whatIsNoPriceOfCoinsThatWentKeepsTheFormOpenAndSaysSo() {
        val form = open(went)
        val wrong = listOf("" to R.string.estimate_price_wrong, "10000000000000000" to R.string.sale_price_range)
        for ((price, said) in wrong) {
            fields().single().type(price)
            save(form)
            assertTrue(price, form.isShowing)
            assertEquals(price, 1, says(text(said)))
        }
        assertEquals(emptyMap<String, Correction>(), kept())
    }

    @Test fun anEstimateThatCannotBeGivenBackIsSaidSoAndTheFormStaysOpen() {
        val id = came
        ExchangeCorrections.keep(activity, bybit, id, Correction(1_800.0))
        val form = open(id)
        val inTheWay = inTheWayOfWriting()

        UiDialogs.neutral(form).press()
        shown()

        assertTrue(form.isShowing)
        assertEquals(1, says(text(R.string.estimate_not_kept)))
        inTheWay.deleteRecursively()
        assertEquals(mapOf(id to Correction(1_800.0)), kept())
    }

    /** With what is no date in the field, the calendar opens at the last day it has. */
    @Test fun theCalendarOpensAtTheDayTheCoinsWereSeenWhenTheFieldHasNoDate() {
        open(came)
        fields()[DATE].type("31-02-2023")
        assertTrue(UiNodes.find(view(), "Выбрать дату")!!.click())
        shown()

        val picker = (ShadowDialog.getLatestDialog() as DatePickerDialog).datePicker
        assertEquals(listOf(2026, 3, 5), listOf(picker.year, picker.month + 1, picker.dayOfMonth))
    }

    @Test fun theDayIsPickedFromACalendarThatEndsOnTheDayTheCoinsWereSeen() {
        val form = open(came)
        assertTrue(UiNodes.find(view(), "Выбрать дату")!!.click())
        shown()

        val picker = ShadowDialog.getLatestDialog() as DatePickerDialog
        val opened = picker.datePicker.let { listOf(it.year, it.month + 1, it.dayOfMonth) }
        assertEquals("At the date in the field", listOf(2026, 3, 5), opened)
        val last = LocalDate.parse("2026-03-05").atTime(LocalTime.MAX).atZone(ZoneId.systemDefault())
        assertEquals("No day after it", last.toInstant().toEpochMilli(), picker.datePicker.maxDate)
        picker.updateDate(2023, 4, 10)
        picker.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        shown()

        assertEquals("10-05-2023", UiDates.fields(form.window!!.decorView)[DATE].text)
        assertTrue(UiNodes.find(form.window!!.decorView, "Выбрать дату")!!.click())
        shown()
        val again = (ShadowDialog.getLatestDialog() as DatePickerDialog).datePicker
        assertEquals("At the day picked", listOf(2023, 5, 10), listOf(again.year, again.month + 1, again.dayOfMonth))
    }

    @Test fun nothingOpensForARecordThatIsNoEstimate() {
        connect(Exchanges.BINANCE)
        sees(Exchanges.BINANCE, "2026-03-01", "USDT 40000 at 1")
        val bought = ExchangeTrade("t1", at("2026-03-05"), "BTC", "USDT", TradeFill(true, 0.5, 60_000.0), null)
        ExchangeHistories.readTrades(activity, Exchanges.BINANCE) {
            object : TradeSource {
                override fun trades(cursor: String, held: Set<String>) = TradePage(listOf(bought), "next", false)
            }
        }
        sees(Exchanges.BINANCE, "2026-03-06", "BTC 0.5 at 61000", "USDT 10000 at 1")
        val trade = held().purchases.single { it.coin == "bitcoin" }
        assertFalse("The story has a trade's record", held().estimate(trade.id))
        val before = ShadowDialog.getShownDialogs().size

        forms.show(trade.id)
        forms.show("a-record-of-the-users-own")
        shown()

        assertEquals(before, ShadowDialog.getShownDialogs().size)
    }

    @Test fun nothingOpensWhileAmountsAreHidden() {
        revealed = false
        val before = ShadowDialog.getShownDialogs().size

        forms.show(came)
        shown()

        assertEquals(before, ShadowDialog.getShownDialogs().size)
    }

    @Test fun aCorrectionThatCannotBeKeptIsSaidSoAndTheFormStaysOpen() {
        val id = came
        val form = open(id)
        fields()[PRICE].type("1800")
        val inTheWay = inTheWayOfWriting()

        save(form)

        assertTrue(form.isShowing)
        assertEquals(1, says(text(R.string.estimate_not_kept)))
        inTheWay.deleteRecursively()
        assertEquals(emptyMap<String, Correction>(), kept())
    }

    private companion object {
        const val NOON = 12
        const val DATE = 0
        const val PRICE = 1
    }
}
