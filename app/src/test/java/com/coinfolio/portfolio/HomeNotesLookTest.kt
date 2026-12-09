package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.kit.DrawnRow
import com.coinfolio.portfolio.ui.kit.EyeLook
import com.coinfolio.portfolio.ui.kit.HeadingEye
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.function.IntFunction
import kotlin.math.roundToInt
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
 * The notes of the home page, pixel for pixel as the screen shows them: in the list of coins while the portfolio
 * loads, when it cannot be counted, when it is empty and when the search finds nothing, under a coin whose balance
 * went below zero (in its colour, and muted while the amounts are hidden), and in the summary when a balance is
 * negative. In the light and dark themes and in English. Each
 * note is recorded in home-notes/, so it can be drawn another way (by Compose) and shown to look the same. The note
 * of «Что произошло сегодня» is drawn with its whole card (TodayCardLookTest).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class HomeNotesLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val model = PortfolioViewModel(SavedStateHandle(), AppContainer.of(activity).settings)

    private var ready = true
    private var hidden = false
    private var failing = false
    private var buys = BUYS
    private var operations = emptyList<Portfolio.BalanceOperation>()

    /** A note: the [text] it shows and how the page is drawn with it. */
    private class Scene(
        val name: String,
        val text: String,
        val draw: HomeNotesLookTest.(ViewKit, LinearLayout) -> Unit,
    )

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        I18n.use(false)
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    private fun snapshot(): PortfolioAnalytics.Snapshot {
        if (failing) throw IllegalArgumentException(BROKEN)
        return PortfolioAnalytics.calculate(Portfolio.holdings(buys, operations), QUOTES, emptyMap())
    }

    /** The list of coins, as the home page shows it. */
    private fun rows(kit: ViewKit) = PortfolioRows(activity, kit, motion, object : PortfolioRows.Host {
        override fun amountsHidden() = hidden
        override fun ledgerReady() = ready
        override fun snapshot() = this@HomeNotesLookTest.snapshot()
        override fun model() = model
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun quotes() = QUOTES
        override fun history(coin: String): BalanceRecorder.AssetHistoryState? = null
        override fun privateMessage(message: String) = message
        override fun list(): RowsList? = null
        override fun showRows(count: Int, makeRow: IntFunction<DrawnRow>) = Unit
        override fun screenRoot(): View? = null
        override fun scrollIdle() = true
        override fun openAsset(coin: String) = Unit
        override fun render() = Unit
    })

    /** The summary at the top of the home page. */
    private fun summary(kit: ViewKit) = HomeSummary(activity, kit, motion, object : HomeSummary.Host {
        override fun amountsHidden() = false
        override fun ledgerReady() = ready
        override fun snapshot() = this@HomeNotesLookTest.snapshot()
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
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The view that shows [text]: a text view, or the Compose view that draws it. */
    private fun holding(view: View, text: String): View? = when (view) {
        is TextView, is ComposeView -> view.takeIf { UiNodes.texts(it).any { node -> node.value == text } }
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { holding(view.getChildAt(it), text) }
        else -> null
    }

    /**
     * Where the note [text] in [shown] is on screen: the whole view when it shows the note alone; in a view that
     * draws more (a coin's row), the note's line with the space a note has above and below it (KitSpaced).
     */
    private fun noteBounds(shown: View, text: String): Rect {
        val texts = UiNodes.texts(shown)
        if (texts.size == 1) {
            val at = IntArray(2).also { shown.getLocationOnScreen(it) }
            return Rect(at[0], at[1], at[0] + shown.width, at[1] + shown.height)
        }
        val line = texts.first { it.value == text }.bounds
        val space = (NOTE_SPACE_DP * activity.resources.displayMetrics.density).roundToInt()
        return Rect(line.left, line.top - space, line.right, line.bottom + space)
    }

    /** Draws [scene] on the page of [palette] and returns its note, as the screen shows it. */
    private fun show(scene: Scene, palette: AuroraTheme.Palette): Bitmap {
        ready = true
        hidden = false
        failing = false
        buys = BUYS
        operations = emptyList()
        model.query = ""
        val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { hidden }.apply { setPalette(palette) }
        val page = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            val side = (SIDE_DP * resources.displayMetrics.density).toInt()
            setPadding(side, 0, side, 0)
        }
        activity.setContentView(page)
        scene.draw(this, kit, page)
        settle()
        val text = I18n.tr(scene.text).orEmpty()
        val shown = holding(page, text) ?: error("${scene.name}: «$text» is not on the page")
        val screen = drawn(activity.window.decorView)
        val note = noteBounds(shown, text)
        assertTrue("${scene.name}: the note is on screen", note.top >= 0 && note.bottom <= screen.height)
        return Bitmap.createBitmap(screen, note.left, note.top, note.width(), note.height())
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
        val kept = DrawnPictures.keepIfDifferent("HomeNotesLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyNoteIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            I18n.use(english)
            val palette = if (theme == "dark") AuroraTheme.dark() else AuroraTheme.light()
            for (scene in SCENES) {
                val name = "$theme-${if (english) "en" else "ru"}-${scene.name.replace(' ', '-')}"
                compare(name, scene, palette, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to home-notes/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each note, look and language, as `light-ru-rows-empty.png`. */
        const val FOLDER = "home-notes"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val SIDE_DP = 16

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        /** The space above and below a note's line (KitSpaced). */
        const val NOTE_SPACE_DP = 5

        const val NOW = 1_770_000_000_000L
        const val BROKEN = "Суммарный размер портфеля слишком велик или некорректен."

        val BUYS = listOf(
            Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0),
            Portfolio.Purchase("p2", "ethereum", 2.0, 3000.0, "2025-10-01", 6000.0),
        )
        val QUOTES = mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0)

        /** A fee larger than the bitcoin bought: its balance goes below zero. */
        val OVERDRAWN = listOf(Portfolio.BalanceOperation("f1", "bitcoin", "fee", -.6, "2025-10-02", ""))

        val SCENES = listOf(
            Scene("rows loading", "Загружаем портфель…") { kit, page ->
                ready = false
                rows(kit).addTo(page)
            },
            Scene("rows broken", BROKEN) { kit, page ->
                failing = true
                rows(kit).addTo(page)
            },
            Scene("rows empty", "Начните с первой покупки") { kit, page ->
                buys = emptyList()
                rows(kit).addTo(page)
            },
            Scene("rows not found", "Активы не найдены") { kit, page ->
                model.query = "zzz"
                rows(kit).addTo(page)
            },
            Scene("row overdrawn", "Проверьте остаток") { kit, page ->
                operations = OVERDRAWN
                rows(kit).addTo(page)
            },
            Scene("row overdrawn hidden", "Проверьте остаток") { kit, page ->
                hidden = true
                operations = OVERDRAWN
                rows(kit).addTo(page)
            },
            Scene("summary overdrawn", "Отрицательный остаток. Проверьте операции.") { kit, page ->
                operations = OVERDRAWN
                summary(kit).addTop(page, LinearLayout(activity), null)
            },
        )
    }
}
