package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.CoinGeckoClient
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
 * The card «Что произошло сегодня» on the home page, whole and pixel for pixel as the screen shows it: while
 * yesterday's quotes are awaited, after one coin moved, after several moved both ways (three are listed), after a
 * fall, and with the amounts hidden. In the light and dark themes and in English, over its artwork. Each is recorded
 * in today-card/, so the card can be drawn another way (by Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class TodayCardLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))

    private var hidden = false

    /** A state of the card: the coins' moves over 24 hours (percent) and whether the amounts are hidden. */
    private class Scene(val name: String, val moves: Map<String, Double>, val hidden: Boolean = false)

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        AppLanguage.use(false)
        CoinGeckoClient.CHANGE_24H.keys.removeAll(QUOTES.keys)
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** The summary at the top of the home page, with the portfolio of four coins. */
    private fun summary(kit: ViewKit) = HomeSummary(activity, kit, motion, object : HomeSummary.Host {
        override fun amountsHidden() = hidden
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

    /** Draws the card of [scene] on the page of [palette] and returns it, as the screen shows it. */
    private fun show(scene: Scene, palette: AuroraTheme.Palette): Bitmap {
        hidden = scene.hidden
        CoinGeckoClient.CHANGE_24H.keys.removeAll(QUOTES.keys)
        CoinGeckoClient.CHANGE_24H.putAll(scene.moves)
        // The same artwork behind the card in every run (one is otherwise chosen at random).
        LivingArt.setMode(activity, LivingArt.MODE_FIXED)
        val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { hidden }.apply { setPalette(palette) }
        val density = activity.resources.displayMetrics.density
        val side = (SIDE_DP * density).toInt()
        // The card and «Анализ портфеля», drawn as the page draws them.
        val page = partsView(activity, partsOf { summary(kit).addToday(it, true) }, Rect(side, 0, side, 0))
        page.setBackgroundColor(palette.background)
        activity.setContentView(page)
        settle()
        // The card, under the space over it; then «Анализ портфеля».
        val card = partBounds(page).first().under(CARD_TOP_DP, density)
        val screen = drawn(activity.window.decorView)
        assertTrue("${scene.name}: the card is on screen", card.top >= 0 && card.bottom <= screen.height)
        return Bitmap.createBitmap(screen, card.left, card.top, card.width(), card.height())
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

    /** Draws [scene] and holds it against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, scene: Scene, palette: AuroraTheme.Palette, out: File?): String? {
        val drawn = show(scene, palette)
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("TodayCardLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyStateIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            AppLanguage.use(english)
            val palette = if (theme == "dark") AuroraTheme.dark() else AuroraTheme.light()
            for (scene in SCENES) {
                val name = "$theme-${if (english) "en" else "ru"}-${scene.name.replace(' ', '-')}"
                compare(name, scene, palette, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to today-card/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-mixed.png`. */
        const val FOLDER = "today-card"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val SIDE_DP = 16

        /** The card is 18dp under what is over it on the page. */
        const val CARD_TOP_DP = 18

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        const val NOW = 1_770_000_000_000L

        val BUYS = listOf(
            Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0),
            Portfolio.Purchase("p2", "ethereum", 2.0, 3000.0, "2025-10-01", 6000.0),
            Portfolio.Purchase("p3", "solana", 10.0, 140.0, "2025-10-01", 1400.0),
            Portfolio.Purchase("p4", "cardano", 1000.0, .6, "2025-10-01", 600.0),
        )
        val QUOTES = mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0, "solana" to 152.0, "cardano" to .71)

        /** Four coins moved both ways: the three that moved the portfolio most are listed. */
        val MIXED = mapOf("bitcoin" to 2.5, "ethereum" to -6.1, "solana" to 12.3, "cardano" to -.4)

        val SCENES = listOf(
            Scene("waiting", emptyMap()),
            Scene("one up", mapOf("bitcoin" to 10.0)),
            Scene("mixed", MIXED),
            Scene("down", mapOf("bitcoin" to -3.2, "ethereum" to -1.5)),
            Scene("hidden", MIXED, hidden = true),
        )
    }
}
