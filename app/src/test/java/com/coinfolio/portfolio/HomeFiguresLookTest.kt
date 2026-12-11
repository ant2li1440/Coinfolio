package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.kit.EyeLook
import com.coinfolio.portfolio.ui.kit.HeadingEye
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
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
 * The three figures under the portfolio's value on the home page («Инвестировано», «Результат», «Доходность»
 * between thin rules), whole and pixel for pixel as the screen shows them: after a gain and a loss, with the amounts
 * hidden, while loading, without a full valuation and with large amounts; on a usual phone and on narrower and wider
 * pages, where the small capitals shrink to stay on one line. In the light and dark themes and in English. Each is
 * recorded in home-figures/, so the figures can be drawn another way (by Compose) and shown to look the same. And
 * in every state each label and each amount is whole on one line, the three amounts at one size.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w600dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class HomeFiguresLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))

    private var scene = SCENES.first()

    /**
     * A state of the figures: the purchases and quotes behind them, whether the ledger is loaded, whether the
     * amounts are hidden, and the width of the page's column in dp.
     */
    private class Scene(
        val name: String,
        val buys: List<Portfolio.Purchase> = BUYS,
        val quotes: Map<String, Double> = QUOTES,
        val ready: Boolean = true,
        val hidden: Boolean = false,
        val width: Int = USUAL_DP,
    )

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** The summary at the top of the home page, for the portfolio of the scene being drawn. */
    private fun summary(kit: ViewKit) = HomeSummary(activity, kit, motion, object : HomeSummary.Host {
        override fun amountsHidden() = scene.hidden
        override fun ledgerReady() = scene.ready
        override fun snapshot(): PortfolioAnalytics.Snapshot =
            PortfolioAnalytics.calculate(Portfolio.holdings(scene.buys), scene.quotes, emptyMap())
        override fun quotes() = scene.quotes
        override fun quoteTime() = 0L
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun uid(): String? = null // nothing is published for the widget
        override fun now() = NOW
        override fun priceAt(coin: String, at: Long): Double? = null
        override fun portfolioAllTime(): PerformanceSeries.Frame? = null
        override fun eye() = HeadingEye(EyeLook(false, true, 0)) {}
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
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Draws the figures of [shown] on the page of [palette] and returns them, as the screen shows them. */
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
        // The column under the value, as the page draws it: only the figures (not the value over them).
        val content = partsView(activity, partsOf { summary(kit).addTop(it, Rect(), null) }.drop(1))
        page.addView(content, LinearLayout.LayoutParams((shown.width * density).toInt(), -2))
        activity.setContentView(page)
        settle()
        val screen = drawn(activity.window.decorView)
        val at = IntArray(2).also { content.getLocationOnScreen(it) }
        assertTrue("${shown.name}: the figures are on screen", at[1] >= 0 && at[1] + content.height <= screen.height)
        return Bitmap.createBitmap(screen, at[0], at[1], content.width, content.height)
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
        val kept = DrawnPictures.keepIfDifferent("HomeFiguresLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyStateIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            AppLanguage.use(english)
            val palette = if (theme == "dark") AuroraTheme.dark() else AuroraTheme.light()
            for (shown in SCENES) {
                val name = "$theme-${if (english) "en" else "ru"}-${shown.name.replace(' ', '-')}"
                compare(name, shown, palette, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to home-figures/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    /** The texts the figures draw, label and value in turn, as they were laid out. */
    private fun texts(): List<TextLayoutResult> {
        // Only the figures are on screen: what else the summary adds is in a panel that is not.
        val drawn = SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)
        return compose.onAllNodes(drawn, useUnmergedTree = true).fetchSemanticsNodes().map { node ->
            val laid = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(laid)
            laid.single()
        }
    }

    /** What is wrong with the figures on screen, shown [where]: a text not whole on one line, amounts at two sizes. */
    private fun unfit(where: String): List<String> {
        val texts = texts()
        assertEquals("$where: a label and a value for each figure", FIGURES * 2, texts.size)
        val broken = texts.filter { it.lineCount > 1 || it.hasVisualOverflow }
            .map { "$where: «${it.layoutInput.text}» is not whole on one line" }
        val sizes = texts.filterIndexed { index, _ -> index % 2 == 1 }.map { it.layoutInput.style.fontSize }
        return if (sizes.distinct().size > 1) broken + "$where: the amounts are at different sizes $sizes" else broken
    }

    @Test fun everyLabelAndAmountIsWholeOnOneLine() {
        val wrong = mutableListOf<String>()
        for (english in listOf(false, true)) {
            AppLanguage.use(english)
            for (shown in SCENES) {
                show(shown, AuroraTheme.light())
                wrong += unfit("${shown.name} (${if (english) "en" else "ru"})")
            }
        }
        assertEquals("Figures not whole on one line", emptyList<String>(), wrong)
    }

    /**
     * A column with no room yet (0 wide, as for a moment while a page is laid out) still draws the figures: each
     * figure and its amount get no room, never less than none, and nothing fails.
     */
    @Test fun aColumnWithNoRoomDrawsTheFiguresWithoutFailing() {
        scene = SCENES.first()
        val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
            .apply { setPalette(AuroraTheme.light()) }
        val content = partsView(activity, partsOf { summary(kit).addTop(it, Rect(), null) }.drop(1))
        activity.setContentView(LinearLayout(activity).apply { addView(content, LinearLayout.LayoutParams(0, -2)) })
        settle()

        assertEquals(0, content.width)
        assertEquals("a label and a value for each figure", FIGURES * 2, texts().size)
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-gain.png`. */
        const val FOLDER = "home-figures"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val SIDE_DP = 16
        const val FIGURES = 3

        /** The column of a 393dp phone, and of narrower and wider pages (the window is 600dp wide to hold them). */
        const val USUAL_DP = 361
        const val NARROW_DP = 288
        const val TIGHT_DP = 248
        const val WIDE_DP = 560

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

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

        /** Amounts in the millions, longer than a usual figure. */
        val LARGE = listOf(
            Portfolio.Purchase("p1", "bitcoin", 150.0, 60000.0, "2025-10-01", 9_000_000.0),
            Portfolio.Purchase("p2", "ethereum", 900.0, 3000.0, "2025-10-01", 2_700_000.0),
        )

        val SCENES = listOf(
            Scene("gain"),
            Scene("loss", quotes = FALLEN),
            Scene("hidden", hidden = true),
            Scene("loading", ready = false),
            Scene("partial", quotes = PARTIAL),
            Scene("large", buys = LARGE),
            Scene("gain narrow", width = NARROW_DP),
            Scene("large narrow", buys = LARGE, width = NARROW_DP),
            Scene("gain tight", width = TIGHT_DP),
            Scene("gain wide", width = WIDE_DP),
        )
    }
}
