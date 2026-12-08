package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.kit.EyeLook
import com.coinfolio.portfolio.ui.kit.HeadingEye
import com.coinfolio.portfolio.ui.portfolio.HomeTop
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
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
 * The portfolio's value at the top of the home page («Стоимость портфеля» with the display currency switch, the
 * amount beside the eye, and the result for all time), whole and pixel for pixel as the screen shows it: after a
 * gain and a loss, with the amounts hidden, while loading, without a full valuation, with large, very large and
 * absurdly large amounts and with a negative balance; on a usual phone and on a narrower page. In the light and
 * dark themes and in English; and with the system's type made larger. Each is recorded in home-balance/, so the
 * value can be drawn another way (by Compose) and shown to look the same. And in every state the amount is whole on
 * its line.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class HomeBalanceLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))

    private var scene = SCENES.first()
    private var hero: View? = null

    /** The purchases and the operations on balances of a portfolio. */
    private class Ledger(
        val buys: List<Portfolio.Purchase>,
        val operations: List<Portfolio.BalanceOperation> = emptyList(),
    )

    /**
     * A state of the value: the ledger and quotes behind it, whether the ledger is loaded, whether the amounts are
     * hidden, and the width of the page's column in dp.
     */
    private class Scene(
        val name: String,
        val ledger: Ledger = Ledger(BUYS),
        val quotes: Map<String, Double> = QUOTES,
        val ready: Boolean = true,
        val hidden: Boolean = false,
        val width: Int = USUAL_DP,
    )

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        I18n.use(false)
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** The summary at the top of the home page, for the portfolio of the scene being drawn. */
    private fun summary(kit: ViewKit) = HomeSummary(activity, kit, motion, object : HomeSummary.Host {
        override fun amountsHidden() = scene.hidden
        override fun ledgerReady() = scene.ready
        override fun snapshot(): PortfolioAnalytics.Snapshot =
            PortfolioAnalytics.calculate(
                Portfolio.holdings(scene.ledger.buys, scene.ledger.operations),
                scene.quotes,
                emptyMap(),
            )
        override fun quotes() = scene.quotes
        override fun quoteTime() = 0L
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun uid(): String? = null // nothing is published for the widget
        override fun now() = NOW
        override fun priceAt(coin: String, at: Long): Double? = null
        override fun portfolioAllTime(): PerformanceSeries.Frame? = null
        override fun eye() = HeadingEye(EyeLook(scene.hidden, true, kit.accent)) {}
        override fun bookName() = "Основной"
        override fun showBooks() = Unit
        override fun toggleTheme() = Unit
        override fun setDisplayCurrency(code: String) = Unit
        override fun openHistory() = Unit
        override fun openToday() = Unit
        override fun openInsights() = Unit
    })

    /** Runs what is due, with the clock moved on so the page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Draws the value of [shown] on the page of [palette] and returns it, as the screen shows it. */
    private fun show(shown: Scene, palette: AuroraTheme.Palette): Bitmap {
        scene = shown
        val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { shown.hidden }.apply { setPalette(palette) }
        val density = activity.resources.displayMetrics.density
        val page = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            val side = (SIDE_DP * density).toInt()
            setPadding(side, 0, side, 0)
        }
        // The top of the home page's header: the brand row, then the value (the figures go to a panel off screen).
        val hero = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        page.addView(hero, LinearLayout.LayoutParams((shown.width * density).toInt(), -2))
        this.hero = hero
        activity.setContentView(page)
        summary(kit).addTop(hero, LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }, null)
        settle()
        val screen = drawn(activity.window.decorView)
        val value = UiNodes.tagged(hero, HomeTop.BALANCE_TAG).single()
        assertTrue("${shown.name}: the value is on screen", value.top >= 0 && value.bottom <= screen.height)
        return Bitmap.createBitmap(screen, value.left, value.top, value.width(), value.height())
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
        val kept = DrawnPictures.keepIfDifferent("HomeBalanceLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    /** Every state in each of [runs] (a look and whether in English) as recorded, under names begun by [type]. */
    private fun assertDrawnAsRecorded(runs: List<Pair<String, Boolean>>, type: String = "") {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in runs) {
            I18n.use(english)
            val palette = if (theme == "dark") AuroraTheme.dark() else AuroraTheme.light()
            for (shown in SCENES) {
                val name = "$type$theme-${if (english) "en" else "ru"}-${shown.name.replace(' ', '-')}"
                compare(name, shown, palette, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to home-balance/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyStateIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS)

    /**
     * With the system's type made larger, as people set it, the value has less room for its size, and the amount
     * is sized by its height as well as by its width. On Android 13 type grows evenly; on Android 14 large type grows
     * less than small type, up to twice. In the light look, in Russian.
     */
    @Config(fontScale = LARGER_TYPE)
    @Test
    fun largerTypeIsDrawnAsRecorded() = assertDrawnAsRecorded(listOf("light" to false), "type-130-")

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE)
    @Test
    fun largestTypeOnAndroid14IsDrawnAsRecorded() =
        assertDrawnAsRecorded(listOf("light" to false), "type-200-android-14-")

    /** Every text in [view] and the views it holds. */
    private fun texts(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    /**
     * A text of the value as laid out: what it says, its size in pixels, whether it is whole on one line, and its
     * [lines]. Its words are whole when its lines break only between them: each line but the last ends in a space.
     */
    private class Laid(val text: String, val size: Float, val whole: Boolean, val lines: List<String>) {
        val wordsWhole get() = lines.dropLast(1).all { it.endsWith(' ') }
        val shownLines get() = lines.joinToString(" / ") { "«$it»" }
    }

    /** The texts of the value on screen, drawn by TextViews and by Compose alike. */
    private fun laid(): List<Laid> {
        val views = texts(hero!!).map { view ->
            val layout = view.layout
            val room = view.width - view.totalPaddingLeft - view.totalPaddingRight
            val whole = layout.lineCount == 1 && layout.getLineEnd(0) == view.text.length &&
                ceil(layout.getLineWidth(0)) <= room
            val text = view.text.toString()
            val lines = (0 until layout.lineCount)
                .map { text.substring(layout.getLineStart(it), layout.getLineEnd(it)) }
            Laid(text, view.textSize, whole, lines)
        }
        // Only the value's texts: the brand row is over it, and the figures the summary adds go to a panel off screen.
        val drawn = SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult) and
            hasAnyAncestor(hasTestTag(HomeTop.BALANCE_TAG))
        val composed = compose.onAllNodes(drawn, useUnmergedTree = true).fetchSemanticsNodes().map { node ->
            val results = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
            val result = results.single()
            val text = result.layoutInput.text.text
            // Not hasVisualOverflow: the result semantics hand over lays the line out in all the room there is, so it
            // reads as wider than a text as wide as itself. What counts is that the line fits the room and is whole.
            val room = result.layoutInput.constraints.maxWidth
            val whole = result.lineCount == 1 && result.getLineEnd(0) == text.length &&
                ceil(result.multiParagraph.getLineWidth(0)) <= room && !result.didOverflowHeight
            val lines = (0 until result.lineCount)
                .map { text.substring(result.getLineStart(it), result.getLineEnd(it)) }
            val size = with(result.layoutInput.density) { result.layoutInput.style.fontSize.toPx() }
            Laid(text, size, whole, lines)
        }
        return views + composed
    }

    /** What is wrong with the amount on screen, shown [where]: null when it is whole on its one line. */
    private fun cut(where: String): String? {
        val amount = laid().maxBy { it.size } // the amount is the largest text of the value
        return if (amount.whole) null else "$where: «${amount.text}» is cut"
    }

    /** In every state, in Russian and in English, the amount is whole on its line. */
    private fun assertAmountsWhole() {
        val wrong = mutableListOf<String>()
        for (english in listOf(false, true)) {
            I18n.use(english)
            for (shown in SCENES) {
                show(shown, AuroraTheme.light())
                cut("${shown.name} (${if (english) "en" else "ru"})")?.let { wrong += it }
            }
        }
        assertEquals("Amounts cut", emptyList<String>(), wrong)
    }

    @Test fun theAmountIsWholeOnItsLine() = assertAmountsWhole()

    @Config(fontScale = LARGER_TYPE)
    @Test
    fun theAmountIsWholeWithLargerType() = assertAmountsWhole()

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE)
    @Test
    fun theAmountIsWholeWithTheLargestType() = assertAmountsWhole()

    /**
     * The display currency beside «Стоимость портфеля» stays whole on its line with the largest type, in every
     * state and both languages: the label gives way to it and breaks between its words instead.
     */
    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE)
    @Test
    fun theCurrencyIsWholeWithTheLargestType() {
        val wrong = mutableListOf<String>()
        for (english in listOf(false, true)) {
            I18n.use(english)
            for (shown in SCENES) {
                show(shown, AuroraTheme.light())
                val currency = laid().single { it.text.endsWith("▾") }
                val where = "${shown.name} (${if (english) "en" else "ru"})"
                if (!currency.whole) wrong += "$where: «${currency.text}» is broken"
            }
        }
        assertEquals("Currencies broken", emptyList<String>(), wrong)
    }

    /**
     * In every state, in Russian and in English, each text of the value breaks only between its words: an amount is
     * never split inside its figures, as «+$138 60» over «0 000,00».
     */
    private fun assertWordsWhole() {
        val wrong = mutableListOf<String>()
        for (english in listOf(false, true)) {
            I18n.use(english)
            for (shown in SCENES) {
                show(shown, AuroraTheme.light())
                val where = "${shown.name} (${if (english) "en" else "ru"})"
                wrong += laid().filter { !it.wordsWhole }.map { "$where: ${it.shownLines}" }
            }
        }
        assertEquals("Words broken", emptyList<String>(), wrong)
    }

    @Test fun theWordsAreWhole() = assertWordsWhole()

    @Config(fontScale = LARGER_TYPE)
    @Test
    fun theWordsAreWholeWithLargerType() = assertWordsWhole()

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE)
    @Test
    fun theWordsAreWholeWithTheLargestType() = assertWordsWhole()

    /**
     * With the system's type made larger on Android 13, the result for all time under the value — the change on its
     * pill and the amount — is the size its TextViews gave it: 13sp grown evenly, in pixels as TypedValue works them
     * out. Not as Compose grows it, which on every Android grows 13sp a little more than evenly at this scale.
     */
    @Config(fontScale = LARGER_TYPE)
    @Test
    fun theResultIsTheSizeItsTextViewsGaveIt() {
        I18n.use(false)
        show(SCENES.first { it.name == "gain" }, AuroraTheme.light())
        val result = laid().filter { it.text.startsWith("↗ ") || it.text.endsWith(" за всё время") }
        val metrics = activity.resources.displayMetrics
        val expected = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, RESULT_SP, metrics)
        assertEquals("the change and the amount", 2, result.size)
        for (text in result) assertEquals("«${text.text}»", expected, text.size, SIZE_TOLERANCE)
    }

    /** The amount in a picture: the first row with its ink, and its darkest ink (red, green and blue summed). */
    private data class Ink(val top: Int, val darkest: Int)

    /** The amount's ink in [screen] within [at], on a page of [background]. */
    private fun ink(screen: Bitmap, at: Rect, background: Int): Ink {
        var top = -1
        var darkest = Int.MAX_VALUE
        for (y in at.top until at.bottom) for (x in at.left until at.right) {
            val pixel = screen.getPixel(x, y)
            if (pixel == background) continue
            if (top < 0) top = y
            darkest = minOf(darkest, Color.red(pixel) + Color.green(pixel) + Color.blue(pixel))
        }
        return Ink(top, darkest)
    }

    /**
     * Draws the value of [home] on a light page with Compose's clock held: the amount as it comes on screen, then
     * once its motion is over. The page's clock first moves on [MOTION_MS], as between two prices.
     */
    private fun comingOnScreen(home: HomeSummary): Pair<Ink, Ink> {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(MOTION_MS))
        val palette = AuroraTheme.light()
        val density = activity.resources.displayMetrics.density
        val page = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            val side = (SIDE_DP * density).toInt()
            setPadding(side, 0, side, 0)
        }
        val hero = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        page.addView(hero, LinearLayout.LayoutParams((USUAL_DP * density).toInt(), -2))
        this.hero = hero
        activity.setContentView(page)
        home.addTop(hero, LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }, null)
        // A frame of the page's own clock lays the page out; Compose's clock, held, keeps the motion at its start.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS))
        val first = drawn(activity.window.decorView)
        compose.mainClock.advanceTimeBy(MOTION_MS)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS))
        val last = drawn(activity.window.decorView)
        val at = UiNodes.all(hero).single { it.description.endsWith(". Открыть историю стоимости") }.bounds
        return ink(first, at, palette.background) to ink(last, at, palette.background)
    }

    /**
     * While the app's motion is on, the first amount shown enters, 4dp lower and fainter at first; a changed amount
     * pulses, fainter at first but where it stays; the same amount shown again keeps still, as the amount's View did.
     * With the motion off, a changed amount is drawn where and as it stays at once.
     */
    @Test fun theFirstAmountEntersAndAChangedOnePulses() {
        I18n.use(false)
        compose.mainClock.autoAdvance = false
        motion.start()
        val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
            .apply { setPalette(AuroraTheme.light()) }
        val home = summary(kit)
        val lower = Math.round(ENTER_DP * activity.resources.displayMetrics.density)
        scene = SCENES.first { it.name == "gain" }
        val (entering, entered) = comingOnScreen(home)
        assertEquals("Entering: lower", entered.top + lower, entering.top)
        assertTrue("Entering: fainter", entering.darkest > entered.darkest)
        scene = SCENES.first { it.name == "loss" }
        val (pulsing, pulsed) = comingOnScreen(home)
        assertEquals("A changed amount: where it stays", pulsed.top, pulsing.top)
        assertTrue("A changed amount: fainter", pulsing.darkest > pulsed.darkest)
        val (again, still) = comingOnScreen(home)
        assertEquals("The same amount again: still", still, again)
        motion.setEnabled(false)
        scene = SCENES.first { it.name == "gain" }
        val (unmoved, settled) = comingOnScreen(home)
        assertEquals("With the motion off: as it stays at once", settled, unmoved)
        motion.stop()
    }

    private companion object {
        /** The result's size in sp, as ViewKit.text was given it, and how far a size in pixels may be off. */
        const val RESULT_SP = 13f
        const val SIZE_TOLERANCE = 0.01f

        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-gain.png`. */
        const val FOLDER = "home-balance"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        /** Longer than the amount's motion, and than the 400 ms between two pulses. */
        const val MOTION_MS = 1_000L

        /** A frame of the page's clock. */
        const val FRAME_MS = 16L

        /** How much lower the first amount enters (AuroraMotion.enter). */
        const val ENTER_DP = 4

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val SIDE_DP = 16

        /** The column of a 393dp phone, and of a narrower page. */
        const val USUAL_DP = 361
        const val NARROW_DP = 288

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        /** The system's type 1.3 times larger, and twice as large: the largest Android 14 offers. */
        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        const val NOW = 1_770_000_000_000L

        val BUYS = listOf(
            Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0),
            Portfolio.Purchase("p2", "ethereum", 2.0, 3000.0, "2025-10-01", 6000.0),
            Portfolio.Purchase("p3", "solana", 10.0, 140.0, "2025-10-01", 1400.0),
        )
        val QUOTES = mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0, "solana" to 152.0)

        /** The market fell under the prices paid. */
        val FALLEN = mapOf("bitcoin" to 51200.0, "ethereum" to 2210.0, "solana" to 97.0)

        /** Solana has no quote: the portfolio has no full valuation. */
        val PARTIAL = mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0)

        /** Amounts in the millions, longer than a usual value. */
        val LARGE = listOf(
            Portfolio.Purchase("p1", "bitcoin", 150.0, 60000.0, "2025-10-01", 9_000_000.0),
            Portfolio.Purchase("p2", "ethereum", 900.0, 3000.0, "2025-10-01", 2_700_000.0),
        )

        /** Amounts in the billions: longer than the value's line holds at its smallest size. */
        val HUGE = listOf(
            Portfolio.Purchase("p1", "bitcoin", 15_000.0, 60000.0, "2025-10-01", 900_000_000.0),
            Portfolio.Purchase("p2", "ethereum", 90_000.0, 3000.0, "2025-10-01", 270_000_000.0),
        )

        /**
         * Amounts in the quadrillions, longer than any portfolio: only at the smallest sizes does the value hold
         * them on one line, where they could as well break onto two.
         */
        val VAST = listOf(Portfolio.Purchase("p1", "bitcoin", 1.5e10, 60000.0, "2025-10-01", 9e14))

        /** A fee larger than the Solana held: a negative balance. */
        val OVERDRAWN = listOf(Portfolio.BalanceOperation("o1", "solana", "fee", -12.0, "2025-11-01", ""))

        val SCENES = listOf(
            Scene("gain"),
            Scene("loss", quotes = FALLEN),
            Scene("hidden", hidden = true),
            Scene("loading", ready = false),
            Scene("partial", quotes = PARTIAL),
            Scene("large", Ledger(LARGE)),
            Scene("negative", Ledger(BUYS, OVERDRAWN)),
            Scene("gain narrow", width = NARROW_DP),
            Scene("large narrow", Ledger(LARGE), width = NARROW_DP),
            Scene("huge narrow", Ledger(HUGE), width = NARROW_DP),
            Scene("vast narrow", Ledger(VAST), width = NARROW_DP),
        )
    }
}
