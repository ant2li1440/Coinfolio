package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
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
 * The header at the top of the home page — the brand row, the portfolio's value under it and, behind them, the
 * full-width picture that reaches past the page's margins — whole and pixel for pixel as the screen shows it, from the
 * page's top edge to the header's end: in the light and dark themes and in English, with the Living Art off (no
 * picture), and with the system's type made larger. Each is recorded in home-top/, so the header can be drawn
 * another way (by Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class HomeTopLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        AppLanguage.use(false)
        LivingArt.setEnabled(activity, true)
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** The summary at the top of the home page, with a portfolio of two coins that gained. */
    private fun summary(kit: ViewKit) = HomeSummary(activity, kit, motion, object : HomeSummary.Host {
        override fun amountsHidden() = false
        override fun ledgerReady() = true
        override fun snapshot(): PortfolioAnalytics.Snapshot =
            PortfolioAnalytics.calculate(Portfolio.holdings(BUYS), QUOTES, emptyMap())
        override fun quotes() = QUOTES
        override fun quoteTime() = 0L
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun uid(): String? = null // nothing is published for the widget
        override fun now() = NOW
        override fun priceAt(coin: String, at: Long): Double? = null
        override fun portfolioAllTime(): PerformanceSeries.Frame? = null
        override fun eye() = HeadingEye(EyeLook(false, true, kit.accent)) {}
        override fun bookName() = "Основной"
        override fun showBooks() = Unit
        override fun toggleTheme() = Unit
        override fun chooseDisplayCurrency() = Unit
        override fun openHistory() = Unit
        override fun openToday() = Unit
        override fun openInsights() = Unit
    })

    /** The home page with [padding] round its parts: the header asks only for the summary and the padding. */
    private fun page(kit: ViewKit, padding: Rect) = HomePage(activity, kit, object : HomePage.Host {
        private val summary = summary(kit)
        override fun summary() = summary
        override fun others() = error("not asked")
        override fun model() = error("not asked")
        override fun rows() = error("not asked")
        override fun ledgerReady() = true
        override fun hasRecords() = true
        override fun amountsHidden() = false
        override fun question() = error("not asked")
        override fun list() = null
        override fun padding() = padding
        override fun warmAnalytics() = Unit
        override fun addresses() = error("not asked")
        override fun openExchange(exchange: String) = Unit
        override fun openExchangeSettings() = Unit
        override fun refreshExchanges() = Unit
        override fun render() = Unit
    })

    /** Runs what is due, with the clock moved on so the page's motion and the picture's fade end. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * Draws the header on the page of [palette], with its picture when [art], and returns it as the screen shows it:
     * the page's whole width, from its top edge (the picture reaches over the page's margins) to the header's end.
     */
    private fun show(palette: AuroraTheme.Palette, art: Boolean): Bitmap {
        // The same picture in every run (one is otherwise chosen at random), or none.
        LivingArt.setEnabled(activity, art)
        LivingArt.setMode(activity, LivingArt.MODE_FIXED)
        val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }.apply { setPalette(palette) }
        val density = activity.resources.displayMetrics.density
        // The home page's column, as ScreenFrame makes it on a phone, drawn as one Compose view.
        val side = (SIDE_DP * density).toInt()
        val padding = Rect(side, (TOP_DP * density).toInt(), side, 0)
        val home = page(kit, padding)
        val content = partsView(activity, partsOf { home.addTop(it) }, padding)
        content.setBackgroundColor(palette.background)
        activity.setContentView(content)
        settle()
        val header = partBounds(content).first() // then the three figures
        val screen = drawn(activity.window.decorView)
        val at = IntArray(2).also { content.getLocationOnScreen(it) }
        assertTrue("The header is on screen", at[1] >= 0 && header.bottom <= screen.height)
        return Bitmap.createBitmap(screen, at[0], at[1], content.width, header.bottom - at[1])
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

    /** Draws the header and holds it against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, palette: AuroraTheme.Palette, art: Boolean, out: File?): String? {
        val drawn = show(palette, art)
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("HomeTopLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    private fun assertDrawnAsRecorded(runs: List<Run>, type: String = "") {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for (run in runs) {
            AppLanguage.use(run.english)
            val palette = if (run.dark) AuroraTheme.dark() else AuroraTheme.light()
            compare(type + run.name, palette, run.art, out)?.let { wrong += it }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to home-top/.
        assertEquals("Not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyLookIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS)

    @Config(fontScale = LARGER_TYPE)
    @Test
    fun largerTypeIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-130-")

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE)
    @Test
    fun largestTypeOnAndroid14IsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-200-android-14-")

    /** A look of the header: the theme, the language and whether the picture is behind it. */
    private class Run(val name: String, val dark: Boolean, val english: Boolean, val art: Boolean = true)

    private companion object {
        /** Where the pictures are recorded: one for each look, as `light-ru.png`. */
        const val FOLDER = "home-top"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        /** The home page's margins on a phone (ScreenFrame.begin, not roomy). */
        const val SIDE_DP = 12
        const val TOP_DP = 4

        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        val RUNS = listOf(
            Run("light-ru", dark = false, english = false),
            Run("dark-ru", dark = true, english = false),
            Run("light-en", dark = false, english = true),
            Run("light-ru-no-art", dark = false, english = false, art = false),
        )

        const val NOW = 1_770_000_000_000L

        val BUYS = listOf(
            Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0),
            Portfolio.Purchase("p2", "ethereum", 2.0, 3000.0, "2025-10-01", 6000.0),
        )
        val QUOTES = mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0)
    }
}
