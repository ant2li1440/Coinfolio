package com.coinfolio.portfolio

import android.app.DatePickerDialog
import android.content.DialogInterface
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** The history frame on screen: titles, dates in UTC, what the full and compact charts show, the calendar. */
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

    @Before fun russian() = I18n.use(false)

    /** Lets Compose finish what the test started (see InsightsScreenTest). */
    @After fun settle() {
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    /** The texts [v] shows, whether Views or Compose draw them (it is put on screen for that). */
    private fun texts(v: View): List<String> {
        if (v.parent == null) activity.setContentView(v)
        idle()
        return UiNodes.texts(v).map { it.value }
    }

    private fun frame(): PerformanceSeries.Frame {
        val now = LocalDate.parse("2025-03-01").toEpochDay() * 86_400_000L + 12 * 3_600_000L
        val daily = HashMap<String, Double>()
        var d = LocalDate.parse("2025-01-01")
        while (d.isBefore(LocalDate.parse("2025-03-01"))) { daily[d.toString()] = 100.0; d = d.plusDays(1) }
        val buys = listOf(Portfolio.Purchase("p1", "bitcoin", 1.0, 90.0, "2025-01-10", 90.0))
        return PerformanceSeries.build(buys, emptyList(), mapOf("bitcoin" to daily), emptyMap(),
            mapOf("bitcoin" to 100.0), now - 60_000, now, null).frame("1m")
    }

    @Test fun titlesAndExplanationsForEveryChart() {
        assertEquals(listOf("Стоимость", "Прибыль", "Доходность", "Периоды", "Цена"),
            listOf(PerformanceChartView.Type.VALUE, PerformanceChartView.Type.PROFIT, PerformanceChartView.Type.RETURN,
                PerformanceChartView.Type.BARS, PerformanceChartView.Type.PRICE).map { ChartPanel.title(it) })
        assertEquals("Прибыль = стоимость − вложено. Докупки не дают скачков.",
            ChartPanel.explanation(PerformanceChartView.Type.PROFIT))
    }

    @Test fun barsAreTitledByTheirPeriod() {
        fun bar(start: String, unit: String) = PerformanceSeries.Bar(LocalDate.parse(start), 0, 1.0, unit)
        assertEquals("Прибыль за 02-03-2025", ChartPanel.barTitle(bar("2025-03-02", "day")))
        assertEquals("Прибыль за неделю с 03-03-2025", ChartPanel.barTitle(bar("2025-03-03", "week")))
        assertEquals("Прибыль за 2 кв. 2025", ChartPanel.barTitle(bar("2025-04-01", "quarter")))
        assertEquals("Прибыль за март 2025", ChartPanel.barTitle(bar("2025-03-01", "month")))
    }

    @Test fun timesAreShownInUtc() {
        val at = LocalDate.parse("2025-03-01").toEpochDay() * 86_400_000L + 23 * 3_600_000L + 30 * 60_000L
        assertEquals("01.03.2025 23:30 UTC", ChartPanel.historyTime(at))
        assertEquals("01.03.2025", ChartPanel.axisTime(at, false))
        assertEquals("01.03 23:30", ChartPanel.axisTime(at, true))
    }

    @Test fun theFullChartHasItsHeadingsAndExplanationTheCompactOneOnlyTheChart() {
        val full = LinearLayout(activity)
        panel.render(full, frame(), null, "portfolio/1m", PerformanceChartView.Type.VALUE, false)
        assertTrue((0 until full.childCount).any { full.getChildAt(it) is PerformanceChartView })
        assertTrue(texts(full).contains(ChartPanel.explanation(PerformanceChartView.Type.VALUE)))
        val compact = LinearLayout(activity)
        panel.render(compact, frame(), null, "portfolio/1m", PerformanceChartView.Type.VALUE, true)
        assertEquals(1, compact.childCount)
        assertTrue(compact.getChildAt(0) is PerformanceChartView)
        assertFalse(texts(compact).contains(ChartPanel.explanation(PerformanceChartView.Type.VALUE)))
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
        panel.render(full, frame(), null, "portfolio/1m", PerformanceChartView.Type.VALUE, false)
        idle()
        val shown = first!!
        assertTrue(shown.toString(), shown.contains("Сейчас · 01.03.2025 12:00 UTC"))
        assertTrue(shown.toString(), shown.any { it.startsWith("Стоимость $100,00 · Вложено $90,00") })
    }

    @Test fun theCalendarPicksADayOfTheLineAndTheBarsHaveNone() {
        val full = LinearLayout(activity)
        activity.setContentView(full)
        val frame = frame()
        panel.render(full, frame, null, "portfolio/1m", PerformanceChartView.Type.VALUE, false)
        idle()
        val calendar = UiNodes.find(full, "Выбрать дату")
        assertNotNull("The line has a calendar", calendar)
        assertTrue(calendar!!.button)
        // A 48dp square at the end of the date's line, the first line of the readout; the date takes the rest.
        val at = IntArray(2).also { full.getLocationOnScreen(it) }
        val square = Math.round(CALENDAR_DP * activity.resources.displayMetrics.density)
        assertEquals(Rect(at[0] + full.width - square, at[1], at[0] + full.width, at[1] + square), calendar.bounds)
        val date = UiNodes.texts(full).first()
        assertEquals("Сейчас · 01.03.2025 12:00 UTC", date.value)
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
        panel.render(again, frame, null, "portfolio/1m", PerformanceChartView.Type.VALUE, false)
        idle()
        assertTrue(texts(again).toString(), texts(again).contains("10.02.2025"))
        val bars = LinearLayout(activity)
        activity.setContentView(bars)
        panel.render(bars, frame, null, "portfolio/1m/bars", PerformanceChartView.Type.BARS, false)
        idle()
        assertNull("Bars have no calendar", UiNodes.find(bars, "Выбрать дату"))
        bars.getLocationOnScreen(at)
        assertEquals("The period takes the line", at[0] + bars.width, UiNodes.texts(bars).first().bounds.right)
    }

    private companion object {
        /** The calendar is an icon button: a 48dp square. */
        const val CALENDAR_DP = 48
    }
}
