package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.kit.EyeLook
import com.coinfolio.portfolio.ui.kit.HeadingEye
import com.coinfolio.portfolio.ui.portfolio.HomeTop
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
 * The row at the top of the home page («Coinfolio», the open portfolio's name that switches portfolios and the
 * theme switch), whole and pixel for pixel as the screen shows it: with a short and a long portfolio name, on a
 * usual phone and on a narrower page. In the light and dark themes (the switch shows the sun or the moon) and in
 * English. Each is recorded in home-brand/, so the row can be drawn another way (by Compose) and shown to look the
 * same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class HomeBrandLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))

    private var scene = SCENES.first()

    /** A state of the row: the open portfolio's name and the width of the page's column in dp. */
    private class Scene(val name: String, val book: String, val width: Int = USUAL_DP)

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        I18n.use(false)
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** The summary at the top of the home page, with the portfolio name of the scene being drawn. */
    private fun summary(kit: ViewKit) = HomeSummary(activity, kit, motion, object : HomeSummary.Host {
        override fun amountsHidden() = false
        override fun ledgerReady() = true
        override fun snapshot(): PortfolioAnalytics.Snapshot =
            PortfolioAnalytics.calculate(Portfolio.holdings(emptyList()), emptyMap(), emptyMap())
        override fun quotes() = emptyMap<String, Double>()
        override fun quoteTime() = 0L
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun uid(): String? = null // nothing is published for the widget
        override fun now() = NOW
        override fun priceAt(coin: String, at: Long): Double? = null
        override fun portfolioAllTime(): PerformanceSeries.Frame? = null
        override fun eye() = HeadingEye(EyeLook(false, true, 0)) {}
        override fun bookName() = scene.book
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

    /** Draws the row of [shown] on the page of [palette] and returns it, as the screen shows it. */
    private fun show(shown: Scene, palette: AuroraTheme.Palette): Bitmap {
        scene = shown
        val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }.apply { setPalette(palette) }
        val density = activity.resources.displayMetrics.density
        val page = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            val side = (SIDE_DP * density).toInt()
            setPadding(side, 0, side, 0)
        }
        // The top of the home page's header: the row, then the value (the figures go to a panel off screen).
        val hero = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        page.addView(hero, LinearLayout.LayoutParams((shown.width * density).toInt(), -2))
        activity.setContentView(page)
        summary(kit).addTop(hero, LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }, null)
        settle()
        val screen = drawn(activity.window.decorView)
        val row = UiNodes.tagged(hero, HomeTop.BRAND_TAG).single()
        assertTrue("${shown.name}: the row is on screen", row.top >= 0 && row.bottom <= screen.height)
        return Bitmap.createBitmap(screen, row.left, row.top, row.width(), row.height())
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
        val kept = DrawnPictures.keepIfDifferent("HomeBrandLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyStateIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            I18n.use(english)
            val palette = if (theme == "dark") AuroraTheme.dark() else AuroraTheme.light()
            for (shown in SCENES) {
                val name = "$theme-${if (english) "en" else "ru"}-${shown.name.replace(' ', '-')}"
                compare(name, shown, palette, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to home-brand/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-main.png`. */
        const val FOLDER = "home-brand"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val SIDE_DP = 16

        /** The column of a 393dp phone, and of a narrower page. */
        const val USUAL_DP = 361
        const val NARROW_DP = 288

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        const val NOW = 1_770_000_000_000L

        /** A name longer than the room beside «Coinfolio». */
        const val LONG = "Долгосрочные накопления на пенсию"

        val SCENES = listOf(
            Scene("main", "Основной"),
            Scene("latin", "Trading 2026"),
            Scene("long", LONG),
            Scene("main narrow", "Основной", NARROW_DP),
            Scene("long narrow", LONG, NARROW_DP),
        )
    }
}
