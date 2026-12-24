package com.coinfolio.portfolio

import android.app.DatePickerDialog
import android.content.DialogInterface
import android.graphics.Rect
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.WatchSeries
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

/** The history frame on screen: titles, dates in UTC, what is around the chart, the calendar. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ChartPanelTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val panel = ChartPanel(activity, kit, motion, object : ChartPanel.Host {
        override fun amountsHidden() = false
        override fun symbols(ids: List<String>) = ids.joinToString(", ") { it.uppercase() }
        override fun symbol(coin: String) = "BTC"
        override fun render() { renders++ }
        override fun show(dialog: android.app.Dialog) { dialogs += dialog }
    })
    private var renders = 0
    private val dialogs = mutableListOf<android.app.Dialog>()

    @Before fun russian() = AppLanguage.use(false)

    /** Lets Compose finish what the test started (see InsightsScreenTest). */
    @After fun settle() {
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    /** The texts [v] shows, whether Views or Compose draw them (it is put on screen for that). */
    private fun texts(v: View): List<String> {
        if (v.parent == null) activity.setContentView(v)
        idle()
        return UiNodes.texts(v).map { it.value }
    }

    /** Draws [frame] as the value chart [key] in [full], as the history panel draws the chart's block. */
    private fun render(full: LinearLayout, frame: PerformanceSeries.Frame, key: String) = full.addView(
        blockView(activity, panel.render(frame, null, key, ChartType.VALUE)),
        LinearLayout.LayoutParams(-1, -2),
    )

    private fun frame(horizon: String = "1m"): PerformanceSeries.Frame {
        val now = LocalDate.parse("2025-03-01").toEpochDay() * 86_400_000L + 12 * 3_600_000L
        val daily = HashMap<String, Double>()
        var d = LocalDate.parse("2025-01-01")
        while (d.isBefore(LocalDate.parse("2025-03-01"))) { daily[d.toString()] = 100.0; d = d.plusDays(1) }
        val buys = listOf(Portfolio.Purchase("p1", "bitcoin", 1.0, 90.0, "2025-01-10", 90.0))
        return PerformanceSeries.build(buys, emptyList(), mapOf("bitcoin" to daily), emptyMap(),
            mapOf("bitcoin" to 100.0), now - 60_000, now, null).frame(horizon)
    }

    /** A date is picked on the chart [key], as a tap or the calendar picks it: the chart drawn next shows it. */
    private fun pick(key: String, date: String) {
        @Suppress("UNCHECKED_CAST")
        val dates = ChartPanel::class.java.getDeclaredField("dates").apply { isAccessible = true }
            .get(panel) as MutableMap<String, Long>
        dates[key] = (LocalDate.parse(date).toEpochDay() + 1) * 86_400_000L - 1
    }

    /**
     * A point of the chart of prices (a coin the portfolio has no records of) says its price and how it has changed
     * since the first of the period: a price carried over a missing close is said to be the last known, and a day
     * without a price says there is no quote. Nothing of a value, a balance or a result is said.
     */
    @Test fun aPointOfTheChartOfPricesSaysThePriceAndItsChange() {
        val now = LocalDate.parse("2025-03-01").toEpochDay() * 86_400_000L + 12 * 3_600_000L
        val daily = HashMap<String, Double>()
        var d = LocalDate.parse("2025-01-01")
        while (d.isBefore(LocalDate.parse("2025-03-01"))) { daily[d.toString()] = 100.0; d = d.plusDays(1) }
        daily["2025-01-01"] = 80.0
        // No closes from 1 to 10 February: seven days carry the close of 31 January, three have no price.
        (1..10).forEach { daily.remove("2025-02-%02d".format(it)) }
        val frame = WatchSeries.build(daily, emptyMap(), 120.0, now - 60_000, now, "binancecoin").frame("all")
        fun shown(date: String?): List<String> {
            date?.let { pick("asset/binancecoin/all", it) }
            val full = LinearLayout(activity)
            val block = panel.render(frame, "binancecoin", "asset/binancecoin/all", ChartType.PRICE)
            full.addView(blockView(activity, block), LinearLayout.LayoutParams(-1, -2))
            return texts(full)
        }

        val last = shown(null)
        assertTrue("$last", last.contains("Сейчас · 01.03.2025\u00A012:00\u00A0UTC"))
        assertTrue("$last", last.contains(Formats.unitPrice(120.0)))
        assertTrue("$last", last.contains("Изменение цены за период ${Formats.signedPercent(50.0)}"))
        assertTrue("$last", last.contains(ABOUT_PRICES))
        assertEquals(emptyList<String>(), last.filter { it.contains("Стоимость") || it.contains("Остаток") })

        val carried = shown("2025-02-03")
        assertTrue("$carried", carried.contains("03.02.2025"))
        assertTrue("$carried", carried.contains(Formats.unitPrice(100.0)))
        val change = "Изменение цены за период ${Formats.signedPercent(25.0)}"
        assertTrue("$carried", carried.contains("$change\nПо последней известной цене"))

        val none = shown("2025-02-09")
        assertTrue("$none", none.contains("09.02.2025"))
        assertTrue("$none", none.contains("Нет цены"))
        assertTrue("$none", none.contains("Котировки на эту дату нет"))
        assertEquals(emptyList<String>(), none.filter { it.startsWith("Изменение цены") })
    }

    /** The chart of a coin with records keeps its own facts and explanation, whatever the chart. */
    @Test fun theChartOfACoinWithRecordsSaysNothingOfAPriceChange() {
        val full = LinearLayout(activity)
        val block = panel.render(frame("all"), "bitcoin", "asset/bitcoin/all", ChartType.PRICE)
        full.addView(blockView(activity, block), LinearLayout.LayoutParams(-1, -2))
        val shown = texts(full)
        assertTrue("$shown", shown.contains(ChartPanel.explanation(activity, ChartType.PRICE)))
        assertEquals(emptyList<String>(), shown.filter { it.startsWith("Изменение цены") || it == ABOUT_PRICES })
    }

    @Test fun titlesAndExplanationsForEveryChart() {
        assertEquals(listOf("Стоимость", "Прибыль", "Доходность", "Цена"),
            listOf(ChartType.VALUE, ChartType.PROFIT, ChartType.RETURN,
                ChartType.PRICE).map { ChartPanel.title(activity, it) })
        assertEquals("Прибыль = стоимость − вложено. Докупки не дают скачков.",
            ChartPanel.explanation(activity, ChartType.PROFIT))
    }

    @Test fun timesAreShownInUtc() {
        val at = LocalDate.parse("2025-03-01").toEpochDay() * 86_400_000L + 23 * 3_600_000L + 30 * 60_000L
        assertEquals("01.03.2025\u00A023:30\u00A0UTC", ChartPanel.historyTime(activity, at))
        assertEquals("01.03.2025", ChartPanel.axisTime(activity, at, false))
        assertEquals("01.03\u00A023:30", ChartPanel.axisTime(activity, at, true))
    }

    /**
     * In English the same moments are written as English writes dates: the month by its name. The spaces are
     * no-break ones, so a line never ends inside a date.
     */
    @Test fun inEnglishTimesAreWrittenWithTheMonthsName() {
        AppLanguage.use(true)
        val at = LocalDate.parse("2025-03-01").toEpochDay() * 86_400_000L + 23 * 3_600_000L + 30 * 60_000L
        assertEquals("1\u00A0Mar\u00A02025\u00A023:30\u00A0UTC", ChartPanel.historyTime(activity, at))
        assertEquals("1\u00A0Mar\u00A02025", ChartPanel.axisTime(activity, at, false))
        assertEquals("1\u00A0Mar\u00A023:30", ChartPanel.axisTime(activity, at, true))
    }

    @Test fun theChartHasItsExplanation() {
        val full = LinearLayout(activity)
        render(full, frame(), "portfolio/1m")
        assertTrue(texts(full).contains(ChartPanel.explanation(activity, ChartType.VALUE)))
    }

    /**
     * A page drawn again (another period, new prices) keeps where it was scrolled before its first frame: what is
     * above the chart must be as tall as it will stay from that frame on, so it already shows the date picked.
     */
    @Test fun theDatePickedIsShownFromTheFirstFrame() {
        val full = LinearLayout(activity)
        activity.setContentView(full)
        idle()
        var first: List<String>? = null
        full.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                full.viewTreeObserver.removeOnPreDrawListener(this)
                first = UiNodes.texts(full).map { it.value }
                return true
            }
        })
        render(full, frame(), "portfolio/1m")
        idle()
        val shown = first!!
        assertTrue(shown.toString(), shown.contains("Сейчас · 01.03.2025\u00A012:00\u00A0UTC"))
        assertTrue(shown.toString(), shown.any { it.startsWith("Стоимость $100,00 · Вложено $90,00") })
    }

    @Test fun theCalendarPicksADayOfTheLineAndTheHourlyChartHasNone() {
        val full = LinearLayout(activity)
        activity.setContentView(full)
        val frame = frame()
        render(full, frame, "portfolio/1m")
        idle()
        val calendar = UiNodes.find(full, "Выбрать дату")
        assertNotNull("The line has a calendar", calendar)
        assertTrue(calendar!!.button)
        // A 48dp square at the end of the date's line, the first line of the readout; the date takes the rest.
        val at = IntArray(2).also { full.getLocationOnScreen(it) }
        val square = Math.round(CALENDAR_DP * activity.resources.displayMetrics.density)
        assertEquals(Rect(at[0] + full.width - square, at[1], at[0] + full.width, at[1] + square), calendar.bounds)
        val date = UiNodes.texts(full).first()
        assertEquals("Сейчас · 01.03.2025\u00A012:00\u00A0UTC", date.value)
        assertEquals("The date goes up to the calendar", calendar.bounds.left, date.bounds.right)
        assertTrue(calendar.click())
        val picker = dialogs.single() as DatePickerDialog
        // It opens on the chosen day (the latest), within the chart's first and last days.
        assertEquals(listOf(2025, 2, 1), picker.datePicker.run { listOf(year, month, dayOfMonth) })
        assertEquals(ChartPanel.localCalendarDate(frame.points.first().at), picker.datePicker.minDate)
        assertEquals(ChartPanel.localCalendarDate(frame.points.last().at), picker.datePicker.maxDate)
        picker.updateDate(2025, 1, 10)
        picker.onClick(picker, DialogInterface.BUTTON_POSITIVE)
        assertEquals("A picked day draws the chart again", 1, renders)
        val again = LinearLayout(activity)
        activity.setContentView(again)
        render(again, frame, "portfolio/1m")
        idle()
        assertTrue(texts(again).toString(), texts(again).contains("10.02.2025"))
        val hourly = LinearLayout(activity)
        activity.setContentView(hourly)
        render(hourly, frame("1d"), "portfolio/1d")
        idle()
        assertNull("The hourly chart has no calendar", UiNodes.find(hourly, "Выбрать дату"))
        hourly.getLocationOnScreen(at)
        assertEquals("The date takes the line", at[0] + hourly.width, UiNodes.texts(hourly).first().bounds.right)
    }

    /**
     * The readout, the chart and its explanation are one view, and the chart in it is a control of its own: the
     * calendar comes first, the chart takes the keyboard's focus as it is, and the arrows then step the date the
     * readout shows. A tap on the chart keeps that date for the chart drawn again.
     */
    @Test fun theChartInItsBlockAnswersTheKeyboardAndKeepsTheDateTapped() {
        val full = LinearLayout(activity)
        activity.setContentView(full)
        val frame = frame()
        render(full, frame, "portfolio/1m")
        idle()
        val controls = UiNodes.all(full)
        assertEquals("Выбрать дату", controls.first().description)
        val chart = controls.last()
        assertTrue(chart.description, chart.description.startsWith("График стоимости"))
        assertTrue("The chart takes the keyboard's focus", chart.focus())
        chart.holder.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        chart.holder.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT))
        idle()
        val before = ChartPanel.axisTime(activity, frame.points[frame.points.size - 2].at, false)
        assertEquals("The date before the latest", before, UiNodes.texts(full).first().value)
        assertTrue(chart.click())
        val again = LinearLayout(activity)
        activity.setContentView(again)
        render(again, frame, "portfolio/1m")
        idle()
        assertEquals("The date tapped is kept", before, UiNodes.texts(again).first().value)
    }

    /**
     * The date chosen on a chart is carried to the chart two fingers stretch it to, which is named otherwise: the
     * stretched chart shows that date. A chart with no date chosen leaves the latest on the one stretched from it.
     */
    @Test fun theDateChosenIsCarriedToTheChartStretchedFromIt() {
        val full = LinearLayout(activity)
        activity.setContentView(full)
        val frame = frame()
        render(full, frame, "portfolio/1m")
        idle()
        val chart = UiNodes.all(full).last()
        assertTrue(chart.focus())
        chart.holder.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        chart.holder.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT))
        idle()
        assertTrue(chart.click())
        val chosen = ChartPanel.axisTime(activity, frame.points[frame.points.size - 2].at, false)

        fun stretched(): String {
            val page = LinearLayout(activity)
            activity.setContentView(page)
            val block = panel.render(frame, null, "portfolio/zoom", ChartType.VALUE, null, true)
            page.addView(blockView(activity, block), LinearLayout.LayoutParams(-1, -2))
            idle()
            return UiNodes.texts(page).first().value
        }
        panel.carry("portfolio/1m", "portfolio/zoom")
        assertEquals("The date chosen before the stretch", chosen, stretched())
        panel.carry("portfolio/7d", "portfolio/zoom")
        assertEquals("Сейчас · 01.03.2025\u00A012:00\u00A0UTC", stretched())
    }

    private companion object {
        /** The calendar is an icon button: a 48dp square. */
        const val CALENDAR_DP = 48

        /** Under the chart of prices of a coin without records. */
        const val ABOUT_PRICES =
            "Цена монеты за период. Покупок этой монеты в портфеле нет, поэтому безубыточности и результата нет."
    }
}
