package com.coinfolio.portfolio

import android.app.AlertDialog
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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.asset.AssetViewModel
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import kotlin.math.ceil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The value of the position on a coin's page — «Стоимость позиции», the amount, and the result for all time (the
 * change on its pill and the amount) — pixel for pixel as the screen shows it: while the purchases load, with no
 * position, with a gain and with a loss, with the amounts hidden, with long and very long amounts and with no price
 * for the coin. In the light and dark themes and in English, and with the system's type made larger. Without
 * the artwork behind it (switched off). Each is recorded in coin-value/, so the block can be drawn another way (by
 * Compose) and shown to look the same. And in every state the amount is whole on its line.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class CoinValueLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val model = AssetViewModel(SavedStateHandle())

    private var scene = SCENES.first()

    /**
     * Bitcoin's page with [purchases] at [quote] (no price when null), whether the purchases are [ready] and whether
     * amounts are [hidden].
     */
    private class Scene(
        val name: String,
        val purchases: List<Portfolio.Purchase>,
        val quote: Double? = PRICE,
        val ready: Boolean = true,
        val hidden: Boolean = false,
    )

    /** No artwork behind the page, in Russian, as the app starts. */
    @Before fun plain() {
        LivingArt.setEnabled(activity, false)
        I18n.use(false)
    }

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        I18n.use(false)
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** The holding of the scene's purchases, as the ledger works it out. */
    private fun holding(coin: String): Portfolio.Holding? =
        Portfolio.holdings(scene.purchases).firstOrNull { it.coin == coin }

    /** The page of the scene being drawn: its value as OpenLedger.holdingValue works it out. */
    private fun page(kit: ViewKit) = CoinPage(activity, kit, object : CoinPage.Host {
        override fun amountsHidden() = scene.hidden
        override fun ledgerReady() = scene.ready
        override fun asset(coin: String) = Portfolio.asset(coin)
        override fun holding(coin: String): Portfolio.Holding? = this@CoinValueLookTest.holding(coin)
        override fun holdingValue(holding: Portfolio.Holding): Double? = when {
            !holding.balanceValid -> null
            holding.quantity == 0.0 -> 0.0
            else -> scene.quote?.let { it * holding.quantity }
        }
        override fun quotes() = scene.quote?.let { mapOf(COIN to it) } ?: emptyMap()
        override fun ranks(): Map<String, Int> = mapOf(COIN to 1)
        override fun purchases() = scene.purchases
        override fun operations() = emptyList<Portfolio.BalanceOperation>()
        override fun model() = model
        override fun eye() = View(activity)
        override fun back() = Unit
        override fun addChart(panel: LinearLayout, coin: String) = Unit
        override fun forms(): OperationForms = error("No forms on this page")
        override fun dialog() = AlertDialog.Builder(activity)
        override fun render() = Unit
    })

    /** Runs what is due, with the clock moved on so the page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The page of [shown] on the screen in [palette], and the block at its top: the row, a gold line, the value. */
    private fun show(shown: Scene, palette: AuroraTheme.Palette): ViewGroup {
        scene = shown
        // No logos: the sign shows the coin's letter, as before a logo comes.
        val kit = ViewKit(activity, motion, CoinLogoLoader(activity).apply { close() }) { shown.hidden }
            .apply { setPalette(palette) }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            val side = (SIDE_DP * resources.displayMetrics.density).toInt()
            setPadding(side, 0, side, 0)
        }
        activity.setContentView(content)
        page(kit).render(content, COIN)
        settle()
        // The heading's row (back and the eye), then the frame of the top, with the block last in it.
        val frame = content.getChildAt(1) as ViewGroup
        return frame.getChildAt(frame.childCount - 1) as ViewGroup
    }

    /** Where the value is on screen: from the top of what follows the row and the gold line to the block's end. */
    private fun valueBounds(block: ViewGroup): Rect {
        val at = IntArray(2).also { block.getLocationOnScreen(it) }
        val top = block.getChildAt(VALUE_INDEX).top
        return Rect(at[0], at[1] + top, at[0] + block.width, at[1] + block.height)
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

    /** Draws [shown] and holds its value against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, shown: Scene, palette: AuroraTheme.Palette, out: File?): String? {
        val bounds = valueBounds(show(shown, palette))
        val screen = drawn(activity.window.decorView)
        assertTrue("$name: the value is on screen", bounds.top >= 0 && bounds.bottom <= screen.height)
        val drawn = Bitmap.createBitmap(screen, bounds.left, bounds.top, bounds.width(), bounds.height())
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("CoinValueLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    /** Every scene in each of [runs] (a look and whether in English), named with [prefix]. */
    private fun assertDrawnAsRecorded(runs: List<Pair<String, Boolean>>, prefix: String = "") {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in runs) {
            I18n.use(english)
            val palette = if (theme == "dark") AuroraTheme.dark() else AuroraTheme.light()
            for (shown in SCENES) {
                val name = "$prefix$theme-${if (english) "en" else "ru"}-${shown.name.replace(' ', '-')}"
                compare(name, shown, palette, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to coin-value/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyStateIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS)

    /** With the system's type made larger: evenly on Android 13, less for large type on Android 14 (up to twice). */
    @Config(fontScale = LARGER_TYPE)
    @Test
    fun largerTypeIsDrawnAsRecorded() = assertDrawnAsRecorded(listOf("light" to false), "type-130-")

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE)
    @Test
    fun largestTypeOnAndroid14IsDrawnAsRecorded() =
        assertDrawnAsRecorded(listOf("light" to false), "type-200-android-14-")

    /** Every TextView in [view] and the views it holds. */
    private fun textViews(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { textViews(view.getChildAt(it)) }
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

    /** The value's texts in [block], drawn by TextViews and by Compose alike (read as HomeBalanceLookTest does). */
    private fun laid(block: ViewGroup): List<Laid> {
        val views = (VALUE_INDEX until block.childCount).flatMap { textViews(block.getChildAt(it)) }.map { view ->
            val layout = view.layout
            val room = view.width - view.totalPaddingLeft - view.totalPaddingRight
            val whole = layout.lineCount == 1 && layout.getLineEnd(0) == view.text.length &&
                ceil(layout.getLineWidth(0)) <= room
            val text = view.text.toString()
            val lines = (0 until layout.lineCount)
                .map { text.substring(layout.getLineStart(it), layout.getLineEnd(it)) }
            Laid(text, view.textSize, whole, lines)
        }
        // Only Compose's texts in the value: the row above it and the rest of the page are Compose too.
        val at = IntArray(2).also { block.getLocationInWindow(it) }
        val top = at[1] + block.getChildAt(VALUE_INDEX).top
        val bottom = at[1] + block.height
        val drawn = SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)
        val composed = compose.onAllNodes(drawn, useUnmergedTree = true).fetchSemanticsNodes()
            .filter { it.boundsInWindow.top >= top && it.boundsInWindow.bottom <= bottom }
            .map { node ->
                val results = mutableListOf<TextLayoutResult>()
                node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
                val result = results.single()
                val text = result.layoutInput.text.text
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

    /** What is wrong with the amount of [shown] on screen: null when it is whole on its one line. */
    private fun cut(shown: Scene, english: Boolean): String? {
        val amount = laid(show(shown, AuroraTheme.light())).maxBy { it.size } // the amount is the largest text
        return if (amount.whole) null else "${shown.name} (${if (english) "en" else "ru"}): «${amount.text}» is cut"
    }

    /** In every state, in Russian and in English, the amount is whole on its line. */
    private fun assertAmountsWhole() {
        val wrong = mutableListOf<String>()
        for (english in listOf(false, true)) {
            I18n.use(english)
            for (shown in SCENES) cut(shown, english)?.let { wrong += it }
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
     * In every state, in Russian and in English, each text of the value breaks only between its words: an amount is
     * never split inside its figures, as «+$83 209 815 800 0» over «00,00».
     */
    private fun assertWordsWhole() {
        val wrong = mutableListOf<String>()
        for (english in listOf(false, true)) {
            I18n.use(english)
            for (shown in SCENES) {
                val where = "${shown.name} (${if (english) "en" else "ru"})"
                val broken = laid(show(shown, AuroraTheme.light())).filter { !it.wordsWhole }
                wrong += broken.map { "$where: ${it.shownLines}" }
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

    /** What the value says, in order: the overline, the amount, the change and the result in money (as Formats). */
    @Test fun theValueSaysTheAmountTheChangeAndTheResult() {
        val said = SCENES.associate { shown ->
            val block = show(shown, AuroraTheme.light())
            val top = valueBounds(block).top
            shown.name to UiNodes.texts(block).filter { it.bounds.top >= top }.map { it.value }
        }
        val overline = "СТОИМОСТЬ ПОЗИЦИИ"
        val time = " за всё время"
        val large = LARGE_QUANTITY * PRICE - LARGE_QUANTITY * LARGE_PAID
        val vast = VAST_QUANTITY * PRICE - VAST_QUANTITY * LARGE_PAID
        assertEquals(
            mapOf(
                "loading" to listOf(overline, "Загрузка…", "—", "—$time"),
                "no position" to listOf(overline, Formats.money(0.0), "—", "—$time"),
                "gain" to listOf(
                    overline, Formats.money(HALF * PRICE), "↗ " + Formats.signedPercent(GAIN_PERCENT),
                    Formats.signedMoney(HALF * PRICE - HALF * GAIN_PAID) + time,
                ),
                "loss" to listOf(
                    overline, Formats.money(HALF * PRICE), "↘ " + Formats.signedPercent(LOSS_PERCENT),
                    Formats.signedMoney(HALF * PRICE - HALF * LOSS_PAID) + time,
                ),
                "hidden" to listOf(overline, "••••", "↗ ••••", "••••$time"),
                "large" to listOf(
                    overline, Formats.money(LARGE_QUANTITY * PRICE), "↗ " + Formats.signedPercent(LARGE_PERCENT),
                    Formats.signedMoney(large) + time,
                ),
                "vast" to listOf(
                    overline, Formats.money(VAST_QUANTITY * PRICE), "↗ " + Formats.signedPercent(LARGE_PERCENT),
                    Formats.signedMoney(vast) + time,
                ),
                "no price" to listOf(overline, "—", "—", "—$time"),
            ),
            said,
        )
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-gain.png`. */
        const val FOLDER = "coin-value"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val SIDE_DP = 16

        /** In the block: the row at the top, the gold line, then the value. */
        const val VALUE_INDEX = 2

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        const val COIN = "bitcoin"
        const val PRICE = 68_400.0
        const val HALF = 0.5
        const val GAIN_PAID = 40_000.0
        const val LOSS_PAID = 90_000.0
        const val LARGE_QUANTITY = 1_234_567.0
        const val LARGE_PAID = 1_000.0
        const val VAST_QUANTITY = 1_234_567_000.0

        /** The change against what was paid: (68 400 − 40 000) / 40 000, and so on. */
        const val GAIN_PERCENT = 71.0
        const val LOSS_PERCENT = -24.0
        const val LARGE_PERCENT = 6_740.0

        private fun buy(quantity: Double, price: Double) =
            listOf(Portfolio.Purchase("p1", COIN, quantity, price, "2025-10-01"))

        val SCENES = listOf(
            Scene("loading", buy(HALF, GAIN_PAID), ready = false),
            Scene("no position", emptyList()),
            Scene("gain", buy(HALF, GAIN_PAID)),
            Scene("loss", buy(HALF, LOSS_PAID)),
            Scene("hidden", buy(HALF, GAIN_PAID), hidden = true),
            Scene("large", buy(LARGE_QUANTITY, LARGE_PAID)),
            Scene("vast", buy(VAST_QUANTITY, LARGE_PAID)),
            Scene("no price", buy(HALF, GAIN_PAID), quote = null),
        )
    }
}
