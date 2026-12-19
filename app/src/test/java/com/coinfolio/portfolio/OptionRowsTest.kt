package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.google.firebase.FirebaseApp
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The rows of options on the pages (ViewKit.optionsPart): the coin page's tabs and the history panel's periods,
 * chart types and profit units, in the real MainActivity, as a screen reader, a finger and the screen meet
 * them: the options in order, the chosen one selected and said to be, where the chart types and the profit
 * units stand, what a tap on another one or on the chosen one does, the words in English, and the pixels in
 * the light and dark themes, in English, while a finger is held on an option and after it left, drawn exactly
 * as recorded in options/options.png.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class OptionRowsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()

    /** A page: its [section], the coin it shows ([coin]) or whose history it shows ([history]). */
    private class Scene(val name: String, val section: String, val coin: String?, val history: String?)

    /**
     * A row: what each option is said to be ([prefix] and the option, and [selected] after the chosen one),
     * its [labels] and the [chosen] one.
     */
    private class Row(
        val prefix: String,
        val labels: List<String>,
        val chosen: Int,
        val selected: String = ", выбрано",
    ) {
        fun spoken() = labels.mapIndexed { i, label -> prefix + label + if (i == chosen) selected else "" }
    }

    /**
     * The app in [theme] and in English or Russian, signed in with the fixture's portfolio, charts as new, with
     * the app's [motion] on or off.
     */
    private fun start(theme: String, english: Boolean, motion: Boolean = true) {
        controller?.pause()?.stop()?.destroy()
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(english)
        AuroraTheme.setMode(app, theme)
        OfflineQuotes.install(app)
        // The chosen charts are kept in MainActivity's own preferences: every run starts from the defaults.
        app.getSharedPreferences("MainActivity", 0).edit()
            .remove("chartPortfolio").remove("chartCoin").remove("profitPercent")
            .putBoolean(AuroraMotion.PREFERENCE, motion).commit()
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller!!.get()
        fixture.seed()
    }

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        AppLanguage.use(false)
    }

    /** Draws [scene] and lets what it started settle; the window it is drawn in. */
    private fun show(scene: Scene): View {
        fixture.set("selectedCoinId", scene.coin)
        fixture.set("assetHistoryCoin", scene.history)
        fixture.set("selectedSection", scene.section)
        fixture.invoke("render")
        settle()
        return root()
    }

    private fun root(): View = fixture.activity.window.decorView

    /** Runs what is due, with the clock moved on so a page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The options on screen said to start with [prefix], in drawing order. */
    private fun options(prefix: String) = UiNodes.all(root()).filter { it.description.startsWith(prefix) }

    /** Taps the option said to be [description]. */
    private fun tap(description: String) {
        val option = UiNodes.find(root(), description)
        assertNotNull("«$description» is on screen", option)
        assertTrue("«$description» handled the tap", option!!.click())
        settle()
    }

    /** The rows on screen are [rows], whose options are said to start with [prefixes], and no others. */
    private fun assertRows(name: String, rows: List<Row>, prefixes: List<String> = PREFIXES) {
        val density = fixture.activity.resources.displayMetrics.density
        assertEquals(name, rows.map { it.prefix }, prefixes.filter { options(it).isNotEmpty() })
        for (row in rows) {
            val options = options(row.prefix)
            assertEquals(name, row.spoken(), options.map { it.description })
            assertEquals(name, row.labels.indices.map { it == row.chosen }, options.map { it.selected })
            val texts = UiNodes.texts(root()).filter { text ->
                options.any { it.bounds.contains(text.bounds.centerX(), text.bounds.centerY()) }
            }
            assertEquals("$name: the options show their labels", row.labels.map(::shown), texts.map { it.value })
            for (option in options) {
                assertEquals("$name: «${option.description}» is 40dp high", Math.round(OPTION_DP * density),
                    option.bounds.height())
                assertEquals("$name: the options are in one line", options[0].bounds.top, option.bounds.top)
                assertFalse("$name: «${option.description}» is no button", option.button)
            }
            for (i in 1 until options.size) {
                assertEquals("$name: the options touch", options[i - 1].bounds.right, options[i].bounds.left)
            }
            val widths = options.map { it.bounds.width() }
            assertTrue("$name: the options share the row: $widths", widths.max() - widths.min() <= 1)
        }
    }

    private fun shown(label: String) = shownText(label)

    @Test fun everyRowHasItsOptionsInOrderWithTheChosenOneSelected() {
        start("light", english = false)
        show(COIN)
        assertRows(COIN.name, listOf(TABS, PERIODS, COIN_CHARTS))
        show(HISTORY)
        assertRows(HISTORY.name, listOf(PERIODS, PORTFOLIO_CHARTS))
        show(COIN_HISTORY)
        assertRows(COIN_HISTORY.name, listOf(PERIODS, COIN_CHARTS))
    }

    @Test fun choosingAnotherOptionSelectsItAndShowsWhatItChose() {
        start("light", english = false)
        show(HISTORY)
        tap("Период: 7д")
        val week = Row("Период: ", PERIODS.labels, 1)
        assertRows(HISTORY.name, listOf(week, PORTFOLIO_CHARTS))
        tap("График: Прибыль")
        val profit = Row("График: ", PORTFOLIO_CHARTS.labels, 1)
        assertRows(HISTORY.name, listOf(week, profit, Row("Единицы прибыли: ", listOf("$", "%"), 0)))
        tap("Единицы прибыли: %")
        assertRows(HISTORY.name, listOf(week, profit, Row("Единицы прибыли: ", listOf("$", "%"), 1)))
        // The period is one for every chart; the chart type is chosen apart for the portfolio and for coins.
        show(COIN)
        assertRows(COIN.name, listOf(TABS, week, COIN_CHARTS))
        tap("Вкладка: Операции")
        assertRows(COIN.name, listOf(Row("Вкладка: ", TABS.labels, 1)))
        tap("Вкладка: Обзор")
        assertRows(COIN.name, listOf(TABS, week, COIN_CHARTS))
    }

    /** The profit units say the sign of the currency the amounts are shown in, or the code of one without a sign. */
    @Test fun theProfitUnitsSayTheSignOfTheShownCurrency() {
        start("light", english = false)
        val rates = Formats.rates
        try {
            Formats.rates = rates + mapOf("EUR" to 0.93, "ILS" to 3.7)
            Formats.currency = "EUR"
            show(HISTORY)
            tap("График: Прибыль")
            val profit = Row("График: ", PORTFOLIO_CHARTS.labels, 1)
            assertRows(HISTORY.name, listOf(PERIODS, profit, Row("Единицы прибыли: ", listOf("€", "%"), 0)))
            Formats.currency = "ILS"
            show(HISTORY)
            assertRows(HISTORY.name, listOf(PERIODS, profit, Row("Единицы прибыли: ", listOf("ILS", "%"), 0)))
        } finally {
            Formats.currency = "USD"
            Formats.rates = rates
        }
    }

    @Test fun theChartTypesAreUnderThePeriodsAndTheProfitUnitsAtTheirEnd() {
        start("light", english = false)
        show(HISTORY)
        tap("График: Прибыль")
        val edge = Math.round(EDGE_DP * density())
        val periods = options("Период: ")
        val charts = options("График: ")
        val units = options("Единицы прибыли: ")
        val unitsLeft = units.minOf { it.bounds.left } - edge
        val unitsRight = units.maxOf { it.bounds.right } + edge
        assertEquals("The chart types start where the periods do", periods.minOf { it.bounds.left },
            charts.minOf { it.bounds.left })
        assertEquals("The chart types are 8dp under the periods", Math.round(GAP_DP * density()),
            charts.minOf { it.bounds.top } - edge - (periods.maxOf { it.bounds.bottom } + edge))
        assertEquals("The units end where the periods do", periods.maxOf { it.bounds.right } + edge, unitsRight)
        assertEquals("The units are 96dp wide", Math.round(UNITS_DP * density()), unitsRight - unitsLeft)
        assertEquals("8dp between the chart types and the units", Math.round(GAP_DP * density()),
            unitsLeft - (charts.maxOf { it.bounds.right } + edge))
        assertEquals("The two rows are in one line", charts[0].bounds.top, units[0].bounds.top)
    }

    @Test fun aTapOnAnotherOptionTicksAndOnTheChosenOneNothingHappens() {
        start("light", english = false)
        show(HISTORY)
        val chosen = UiNodes.find(root(), "Период: Всё, выбрано")!!
        val chosenViews = views(chosen.holder)
        assertTrue(chosen.click())
        settle()
        assertTrue("The page was not drawn again", chosen.holder.isAttachedToWindow)
        assertFalse("No tick for the chosen option", chosenViews.any { ticked(it) })
        assertRows(HISTORY.name, listOf(PERIODS, PORTFOLIO_CHARTS))
        val other = UiNodes.find(root(), "Период: 1м")!!
        val otherViews = views(other.holder)
        assertTrue(other.click())
        settle()
        assertTrue("A tick for another option", otherViews.any { ticked(it) })
    }

    private fun ticked(view: View) =
        shadowOf(view).lastHapticFeedbackPerformed() == HapticFeedbackConstants.CLOCK_TICK

    private fun views(view: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += view
        if (view is ViewGroup) for (i in 0 until view.childCount) views(view.getChildAt(i), out)
        return out
    }

    @Test fun inEnglishEveryOptionIsSaidAndShownInEnglish() {
        start("light", english = true)
        show(COIN)
        assertRows(COIN.name, listOf(TABS_EN, PERIODS_EN, COIN_CHARTS_EN), PREFIXES_EN)
    }

    @Test fun withTheAppsMotionOffAHeldOptionIsDrawnAsAtRest() {
        start("light", english = false, motion = false)
        show(HISTORY)
        val lines = lines("Период: ")
        val rest = crop(lines)
        hold("Период: 7д")
        val held = crop(lines)
        release()
        // The row itself: a touch may show the page's scroll bar at the right edge of the screen.
        val right = options("Период: ").maxOf { it.bounds.right } + Math.round(EDGE_DP * density())
        val differs = (0 until rest.height).any { y ->
            (0 until right).any { x -> rest.getPixel(x, y) != held.getPixel(x, y) }
        }
        assertFalse("A held option keeps its size with the app's motion off", differs)
    }

    private fun density() = fixture.activity.resources.displayMetrics.density

    @Test fun everyRowIsDrawnAsRecorded() {
        val bands = mutableListOf<Pair<String, Bitmap>>()
        for ((theme, english) in RUNS) {
            start(theme, english)
            val run = "$theme${if (english) " en" else ""}"
            val (tabs, periods, charts) = if (english) PREFIXES_EN else PREFIXES
            show(COIN)
            for (prefix in listOf(tabs, periods, charts)) bands += "$run coin $prefix" to band(prefix)
            show(HISTORY)
            for (prefix in listOf(periods, charts)) bands += "$run history $prefix" to band(prefix)
            tap(if (english) "Chart: Profit" else "График: Прибыль")
            bands += "$run history profit" to band(charts) // the chart types and the profit units
            // Where the row is before the finger: a held option is drawn smaller, and is measured so by Compose.
            val lines = lines(periods)
            hold(if (english) "Period: 7d" else "Период: 7д")
            bands += "$run history held" to crop(lines)
            release()
            bands += "$run history released" to band(periods)
        }
        val height = bands.sumOf { it.second.height }
        val drawn = Bitmap.createBitmap(bands[0].second.width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(drawn)
        var top = 0
        for ((_, band) in bands) {
            canvas.drawBitmap(band, 0f, top.toFloat(), null)
            top += band.height
        }
        System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let { dir ->
            FileOutputStream(File(dir, "options.png")).use { drawn.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val stream = javaClass.classLoader!!.getResourceAsStream(RECORDED)
        assertNotNull("$RECORDED is missing: run with SCREENS_OUT=<dir> and copy options.png", stream)
        val recorded = stream.use { BitmapFactory.decodeStream(it) }
        DrawnPictures.keepIfDifferent("OptionRowsTest", recorded, drawn)
        assertEquals("Every row is as wide as recorded", recorded.width, drawn.width)
        assertEquals("Every row is as high as recorded", recorded.height, drawn.height)
        val wrong = mutableListOf<String>()
        top = 0
        for ((name, band) in bands) {
            val differs = (top until top + band.height).any { y ->
                (0 until drawn.width).any { x -> recorded.getPixel(x, y) != drawn.getPixel(x, y) }
            }
            if (differs) wrong += name
            top += band.height
        }
        assertEquals("Rows drawn differently", emptyList<String>(), wrong)
    }

    /** The screen lines of the row whose options start with [prefix], with the row's 3dp edge above and below. */
    private fun lines(prefix: String): IntRange {
        val options = options(prefix)
        assertTrue("«$prefix» is on screen", options.isNotEmpty())
        val edge = Math.round(EDGE_DP * fixture.activity.resources.displayMetrics.density)
        return options.minOf { it.bounds.top } - edge until options.maxOf { it.bounds.bottom } + edge
    }

    private fun band(prefix: String): Bitmap = crop(lines(prefix))

    /** [lines] of the screen as it is drawn now. */
    private fun crop(lines: IntRange): Bitmap {
        val screen = drawn(root())
        return Bitmap.createBitmap(screen, 0, lines.first, screen.width, lines.last - lines.first + 1)
    }

    /** A finger put down on the middle of the option said to be [description], and held. */
    private fun hold(description: String) {
        val option = UiNodes.find(root(), description)
        assertNotNull("«$description» is on screen", option)
        touch(MotionEvent.ACTION_DOWN, option!!.bounds.exactCenterX(), option.bounds.exactCenterY())
        settle()
    }

    /** The held finger leaves the screen without tapping. */
    private fun release() {
        touch(MotionEvent.ACTION_CANCEL, 0f, 0f)
        settle()
    }

    private fun touch(action: Int, x: Float, y: Float) {
        val at = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(at, at, action, x, y, 0)
        root().dispatchTouchEvent(event)
        event.recycle()
    }

    /** The whole window, drawn as it is on screen. */
    private fun drawn(root: View): Bitmap {
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, root.width, root.height)
        shadowOf(Looper.getMainLooper()).idle()
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    private companion object {
        const val RECORDED = "options/options.png"
        const val OPTION_DP = 40
        const val EDGE_DP = 3
        const val UNITS_DP = 96
        const val GAP_DP = 8
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L
        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
        val COIN = Scene("coin", "portfolio", "bitcoin", null)
        val HISTORY = Scene("history", "history", null, null)
        val COIN_HISTORY = Scene("coin history", "portfolio", null, "bitcoin")
        val PREFIXES = listOf("Вкладка: ", "Период: ", "График: ", "Единицы прибыли: ")
        val PREFIXES_EN = listOf("Tab: ", "Period: ", "Chart: ", "Profit units: ")
        val PERIOD_LABELS = listOf("24ч", "7д", "1м", "3м", "1г", "3г", "Всё")
        val TABS = Row("Вкладка: ", listOf("Обзор", "Операции"), 0)
        val PERIODS = Row("Период: ", PERIOD_LABELS, 6)
        val PORTFOLIO_CHARTS = Row("График: ", listOf("Стоимость", "Прибыль"), 0)
        val COIN_CHARTS = Row("График: ", listOf("Цена", "Стоимость", "Прибыль"), 0)
        const val SELECTED_EN = ", selected"
        val TABS_EN = Row("Tab: ", listOf("Overview", "Operations"), 0, SELECTED_EN)
        val PERIODS_EN = Row("Period: ", listOf("24h", "7d", "1m", "3m", "1y", "3y", "All"), 6, SELECTED_EN)
        val COIN_CHARTS_EN = Row("Chart: ", listOf("Price", "Value", "Profit"), 0, SELECTED_EN)
    }
}
