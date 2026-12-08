package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.domain.BalanceHistory
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.portfolio.COIN_DIVIDER_TAG
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.function.IntFunction
import kotlin.math.ceil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The coin rows of the home page (the coin's sign, ticker and name, its price, its value and its result), pixel for
 * pixel as the screen shows them: after a gain and a loss, with the amounts hidden, without a quote for a coin, with
 * large and very large holdings, with a price of a fraction of a cent, with a long custom coin and with a negative
 * balance. In the light and dark themes and in English; on a small phone, where the values have less room; on a
 * wide screen, where each row has its 30-day sparkline; and with the system's type made larger. Each is recorded in
 * coin-rows/, so the rows can be drawn another way (by Compose) and shown to look the same. And no amount is cut.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class PortfolioRowsLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))

    /** Closed: each coin shows its sign, never a logo from the network, so the pictures do not depend on it. */
    private val logos = CoinLogoLoader(activity).apply { close() }
    private val model = PortfolioViewModel(SavedStateHandle(), AppContainer.of(activity).settings)
        .apply { sort = PortfolioAnalytics.SORT_SHARE }

    private var scene = SCENES.first()
    private var column: View? = null

    /**
     * A state of the rows: the purchases and the operations on balances behind them, the quotes, and whether the
     * amounts are hidden.
     */
    private class Scene(
        val name: String,
        val buys: List<Portfolio.Purchase> = BUYS,
        val quotes: Map<String, Double> = QUOTES,
        val operations: List<Portfolio.BalanceOperation> = emptyList(),
        val hidden: Boolean = false,
    )

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        I18n.use(false)
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** The rows of the scene being drawn. Every coin has a history of five days, for its sparkline. */
    private fun rows(kit: ViewKit) = PortfolioRows(activity, kit, motion, object : PortfolioRows.Host {
        override fun amountsHidden() = scene.hidden
        override fun ledgerReady() = true
        override fun snapshot(): PortfolioAnalytics.Snapshot =
            PortfolioAnalytics.calculate(Portfolio.holdings(scene.buys, scene.operations), scene.quotes, emptyMap())
        override fun model() = model
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun quotes() = scene.quotes
        override fun history(coin: String): BalanceRecorder.AssetHistoryState =
            BalanceRecorder.AssetHistoryState(null).apply { records = fiveDays(coin) }
        override fun privateMessage(message: String) = message
        override fun list(): ListView? = null
        override fun showRows(count: Int, makeRow: IntFunction<View>) = Unit
        override fun screenRoot(): View? = null
        override fun scrollIdle() = true
        override fun openAsset(coin: String) = Unit
        override fun render() = Unit
    })

    /** Five days of a coin's value: up for the first coin of the list, down for the others. */
    private fun fiveDays(coin: String): List<BalanceHistory.Record> {
        val rising = coin == scene.buys.first().coin
        return List(HISTORY_DAYS) { day ->
            val value = if (rising) BASE_VALUE + day * STEP_VALUE else BASE_VALUE - day * STEP_VALUE
            BalanceHistory.Record(FIRST_DAY + day * DAY_MS, value, BASE_VALUE)
        }
    }

    /** Runs what is due, with the clock moved on so the rows' motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Draws the rows of [shown] on the page of [palette] and returns them, as the screen shows them. */
    private fun show(shown: Scene, palette: AuroraTheme.Palette): Bitmap {
        scene = shown
        val kit = ViewKit(activity, motion, logos) { shown.hidden }.apply { setPalette(palette) }
        val density = activity.resources.displayMetrics.density
        val page = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            val side = (SIDE_DP * density).toInt()
            setPadding(side, 0, side, 0)
        }
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        page.addView(column, LinearLayout.LayoutParams(-1, -2))
        this.column = column
        activity.setContentView(page)
        rows(kit).addTo(column)
        settle()
        val screen = drawn(activity.window.decorView)
        val at = IntArray(2).also { column.getLocationOnScreen(it) }
        assertTrue("${shown.name}: the rows are on screen", at[1] >= 0 && at[1] + column.height <= screen.height)
        return Bitmap.createBitmap(screen, at[0], at[1], column.width, column.height)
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

    /** Draws [shown] and holds it against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, shown: Scene, palette: AuroraTheme.Palette, out: File?): String? {
        val drawn = show(shown, palette)
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("PortfolioRowsLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    /** Every state in each of [runs] (a look and whether in English) as recorded, under names begun by [kind]. */
    private fun assertDrawnAsRecorded(runs: List<Pair<String, Boolean>>, kind: String = "") {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in runs) {
            I18n.use(english)
            val palette = if (theme == "dark") AuroraTheme.dark() else AuroraTheme.light()
            for (shown in SCENES) {
                val name = "$kind$theme-${if (english) "en" else "ru"}-${shown.name.replace(' ', '-')}"
                compare(name, shown, palette, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to coin-rows/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyStateIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS)

    /** Every row but the last ends with a divider a pixel high, as wide as the row. */
    @Test
    fun everyRowButTheLastEndsWithADivider() {
        show(SCENES.first(), AuroraTheme.light())
        val rows = views(column!!).filter { it.contentDescription?.startsWith("Позиция ") == true }
        assertEquals(BUYS.size, rows.size)
        val dividers = rows.map { divider(it as ViewGroup) }
        assertEquals(null, dividers.last())
        for ((row, divider) in rows.zip(dividers).dropLast(1)) {
            val at = IntArray(2).also { row.getLocationOnScreen(it) }
            assertEquals(Rect(at[0], at[1] + row.height - 1, at[0] + row.width, at[1] + row.height), divider)
        }
    }

    /** The divider under [row] on screen: a View a pixel high at its end, or the Compose line tagged as one. */
    private fun divider(row: ViewGroup): Rect? {
        val last = row.getChildAt(row.childCount - 1)
        val at = IntArray(2).also { last.getLocationOnScreen(it) }
        val view = Rect(at[0], at[1], at[0] + last.width, at[1] + last.height)
            .takeIf { last.javaClass == View::class.java }
        return UiNodes.tagged(row, COIN_DIVIDER_TAG).singleOrNull() ?: view
    }

    /** [view] and every view under it. */
    private fun views(view: View): List<View> {
        val group = view as? ViewGroup ?: return listOf(view)
        return listOf(view) + (0 until group.childCount).flatMap { views(group.getChildAt(it)) }
    }

    /** A phone under 360dp wide gives the values a narrower column (99dp instead of 113dp). */
    @Config(qualifiers = "w320dp-h640dp-xxhdpi")
    @Test
    fun aSmallPhoneIsDrawnAsRecorded() = assertDrawnAsRecorded(LIGHT, "small-")

    /** From 425dp wide each row has its coin's 30-day sparkline before the price (not while amounts are hidden). */
    @Config(qualifiers = "w430dp-h900dp-xxhdpi")
    @Test
    fun aWideScreenIsDrawnAsRecorded() = assertDrawnAsRecorded(LIGHT, "wide-")

    /**
     * With the system's type made larger the values have less room for their size: 1.3 times on Android 13, where
     * type grows evenly, and 1.5 times and twice on Android 14, where large type grows less than small type; twice on a
     * small phone too.
     */
    @Config(fontScale = LARGER_TYPE)
    @Test
    fun largerTypeIsDrawnAsRecorded() = assertDrawnAsRecorded(LIGHT, "type-130-")

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE)
    @Test
    fun largestTypeOnAndroid14IsDrawnAsRecorded() = assertDrawnAsRecorded(LIGHT, "type-200-android-14-")

    @Config(sdk = [ANDROID_14], fontScale = LARGE_TYPE)
    @Test
    fun largeTypeOnAndroid14IsDrawnAsRecorded() = assertDrawnAsRecorded(LIGHT, "type-150-android-14-")

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE, qualifiers = "w320dp-h640dp-xxhdpi")
    @Test
    fun largestTypeOnASmallPhoneIsDrawnAsRecorded() = assertDrawnAsRecorded(LIGHT, "small-type-200-android-14-")

    /** Every text in [view] and the views it holds. */
    private fun texts(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    /** The texts Compose draws in [view] and the views it holds (none when the rows have no Compose text). */
    private fun composedTexts(view: View): List<SemanticsNode> = when (view) {
        is ViewRootForTest -> view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
            .filter { SemanticsActions.GetTextLayoutResult in it.config }
        is ViewGroup -> (0 until view.childCount).flatMap { composedTexts(view.getChildAt(it)) }
        else -> emptyList()
    }

    /** A text of the rows as laid out: what it says, and whether it is whole on its one line. */
    private class Laid(val text: String, val whole: Boolean)

    /** The texts of the rows on screen, drawn by TextViews and by Compose alike. */
    private fun laid(column: View): List<Laid> {
        val views = texts(column).map { view ->
            val layout = view.layout
            val room = view.width - view.totalPaddingLeft - view.totalPaddingRight
            val whole = layout.lineCount == 1 && layout.getEllipsisCount(0) == 0 &&
                layout.getLineEnd(0) == view.text.length && ceil(layout.getLineWidth(0)) <= room
            Laid(view.text.toString(), whole)
        }
        val composed = composedTexts(column).map { node ->
            val results = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
            val result = results.single()
            val text = result.layoutInput.text.text
            // Not hasVisualOverflow: the result semantics hand over lays the line out in all the room there is (see
            // HomeBalanceLookTest). What counts is that the line fits the room and is whole.
            val room = result.layoutInput.constraints.maxWidth
            val whole = result.lineCount == 1 && result.getLineEnd(0) == text.length &&
                !result.isLineEllipsized(0) && ceil(result.multiParagraph.getLineWidth(0)) <= room &&
                !result.didOverflowHeight
            Laid(text, whole)
        }
        return views + composed
    }

    /**
     * The amounts of the rows on screen (every text with a digit: prices, values and results; tickers and names may
     * be cut with an ellipsis) that are not whole on their one line, shown [where].
     */
    private fun cutAmounts(column: View, where: String): List<String> = laid(column)
        .filter { laid -> laid.text.any(Char::isDigit) && !laid.whole }
        .map { "$where: «${it.text}» is cut" }

    /** In every state but [left], in Russian and in English, no amount of the rows is cut. */
    private fun assertAmountsWhole(kind: String, left: Set<String> = emptySet()) {
        val wrong = mutableListOf<String>()
        for (english in listOf(false, true)) {
            I18n.use(english)
            for (shown in SCENES.filterNot { it.name in left }) {
                show(shown, AuroraTheme.light())
                wrong += cutAmounts(column!!, "$kind${shown.name} (${if (english) "en" else "ru"})")
            }
        }
        assertEquals("Amounts cut", emptyList<String>(), wrong)
    }

    @Test fun amountsAreWhole() = assertAmountsWhole("")

    @Config(qualifiers = "w320dp-h640dp-xxhdpi")
    @Test
    fun amountsAreWholeOnASmallPhone() = assertAmountsWhole("small ")

    @Config(fontScale = LARGER_TYPE)
    @Test
    fun amountsAreWholeWithLargerType() = assertAmountsWhole("type 1.3 ")

    /** From 1.5 times the price goes under the coin's name, and the value and result have more room. */
    @Config(sdk = [ANDROID_14], fontScale = LARGE_TYPE)
    @Test
    fun amountsAreWholeWithLargeType() = assertAmountsWhole("type 1.5 ")

    @Config(sdk = [ANDROID_14], fontScale = LARGE_TYPE, qualifiers = "w320dp-h640dp-xxhdpi")
    @Test
    fun amountsAreWholeWithLargeTypeOnASmallPhone() = assertAmountsWhole("small type 1.5 ")

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE)
    @Test
    fun amountsAreWholeWithTheLargestType() = assertAmountsWhole("type 2 ")

    /**
     * All but a billion dollars in one coin: on a 320dp phone with twice the type its value and result do not fit
     * even at their smallest, and are cut. The one case left.
     */
    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE, qualifiers = "w320dp-h640dp-xxhdpi")
    @Test
    fun amountsAreWholeWithTheLargestTypeOnASmallPhone() = assertAmountsWhole("small type 2 ", left = setOf("huge"))

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-gain.png`. */
        const val FOLDER = "coin-rows"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val SIDE_DP = 16

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
        val LIGHT = listOf("light" to false)

        /**
         * The system's type 1.3 times larger; 1.5 times, the smallest of Android 14's large sizes; and twice as large,
         * the largest it offers.
         */
        const val LARGER_TYPE = 1.3f
        const val LARGE_TYPE = 1.5f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        const val HISTORY_DAYS = 5
        const val FIRST_DAY = 1_767_225_600_000L // 1 January 2026
        const val DAY_MS = 86_400_000L
        const val BASE_VALUE = 1000.0
        const val STEP_VALUE = 60.0

        val BUYS = listOf(
            Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0),
            Portfolio.Purchase("p2", "ethereum", 2.0, 3000.0, "2025-10-01", 6000.0),
            Portfolio.Purchase("p3", "solana", 10.0, 140.0, "2025-10-01", 1400.0),
        )
        val QUOTES = mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0, "solana" to 152.0)

        /** The market fell under the prices paid. */
        val FALLEN = mapOf("bitcoin" to 51200.0, "ethereum" to 2210.0, "solana" to 97.0)

        /** Solana has no quote: its row has no value. */
        val PARTIAL = mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0)

        /** Holdings worth millions. */
        val LARGE = listOf(
            Portfolio.Purchase("p1", "bitcoin", 150.0, 60000.0, "2025-10-01", 9_000_000.0),
            Portfolio.Purchase("p2", "ethereum", 900.0, 3000.0, "2025-10-01", 2_700_000.0),
        )

        /** Holdings worth billions. */
        val HUGE = listOf(
            Portfolio.Purchase("p1", "bitcoin", 15_000.0, 60000.0, "2025-10-01", 900_000_000.0),
            Portfolio.Purchase("p2", "ethereum", 90_000.0, 3000.0, "2025-10-01", 270_000_000.0),
        )

        /** A coin priced at a fraction of a cent. */
        val TINY = listOf(Portfolio.Purchase("p1", "shiba-inu", 50_000_000.0, 0.00001, "2025-10-01", 500.0))
        val TINY_QUOTES = mapOf("shiba-inu" to 0.00001234)

        /** A coin the app does not know, whose ticker and name are its long id. */
        const val LONG_COIN = "a-very-long-custom-token-of-the-community"
        val LONG = listOf(Portfolio.Purchase("p1", LONG_COIN, 1200.0, 1.0, "2025-10-01", 1200.0)) + BUYS
        val LONG_QUOTES = QUOTES + (LONG_COIN to 1.5)

        /** A fee larger than the Solana held: a negative balance, to be checked. */
        val OVERDRAWN = listOf(Portfolio.BalanceOperation("o1", "solana", "fee", -12.0, "2025-11-01", ""))

        val SCENES = listOf(
            Scene("gain"),
            Scene("loss", quotes = FALLEN),
            Scene("hidden", hidden = true),
            Scene("no quote", quotes = PARTIAL),
            Scene("large", LARGE),
            Scene("huge", HUGE),
            Scene("tiny price", TINY, TINY_QUOTES),
            Scene("long name", LONG, LONG_QUOTES),
            Scene("overdrawn", operations = OVERDRAWN),
        )
    }
}
