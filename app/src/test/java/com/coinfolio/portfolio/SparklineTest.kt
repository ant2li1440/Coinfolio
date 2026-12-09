package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.domain.BalanceHistory
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.kit.DrawnRow
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel
import com.coinfolio.portfolio.ui.portfolio.SPARKLINE_TAG
import java.util.function.IntFunction
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The 30-day sparkline of a home row on a wide screen: its colour follows the direction, a missing
 * day breaks the line and its shading, a flat history is a level line, and it is left out when it
 * would say nothing (hidden amounts, one day, a narrow screen).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w440dp-h900dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SparklineTest {
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val theme = AuroraTheme.palette(activity)
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { hidden }.apply { setPalette(theme) }
    private val model = PortfolioViewModel(SavedStateHandle(), AppContainer.of(activity).settings)
    private var hidden = false
    private var records = emptyList<BalanceHistory.Record>()

    private val rows = PortfolioRows(activity, kit, motion, object : PortfolioRows.Host {
        override fun amountsHidden() = hidden
        override fun ledgerReady() = true
        override fun snapshot(): PortfolioAnalytics.Snapshot = PortfolioAnalytics.calculate(
            Portfolio.holdings(listOf(Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0))),
            mapOf("bitcoin" to 68400.0),
            emptyMap(),
        )
        override fun model() = model
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun quotes() = mapOf("bitcoin" to 68400.0)
        override fun history(coin: String) = BalanceRecorder.AssetHistoryState(null).also { it.records = records }
        override fun privateMessage(message: String) = message
        override fun list(): RowsList? = null
        override fun showRows(count: Int, makeRow: IntFunction<DrawnRow>) = Unit
        override fun screenRoot(): View? = null
        override fun scrollIdle() = true
        override fun openAsset(coin: String) = Unit
        override fun render() = Unit
    })

    @Before fun russian() {
        I18n.use(false)
        model.sort = PortfolioAnalytics.SORT_SHARE
    }

    @After fun close() {
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** Values at noon UTC of the given days after DAY_ZERO. */
    private fun history(vararg points: Pair<Int, Double>) =
        points.map { (day, value) -> BalanceHistory.Record((DAY_ZERO + day) * DAY + DAY / 2, value, 1.0) }

    /** The Compose roots in [view] and the views it holds. */
    private fun roots(view: View): List<ViewRootForTest> = when (view) {
        is ViewRootForTest -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { roots(view.getChildAt(it)) }
        else -> emptyList()
    }

    /**
     * The bitcoin row's sparkline as drawn, on its own (whether its own view or a part of what Compose draws in the
     * row), or null when the row has none.
     */
    private fun sparkline(): Bitmap? {
        val content = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        rows.addTo(content)
        activity.setContentView(content)
        shadowOf(Looper.getMainLooper()).idle()
        content.measure(
            View.MeasureSpec.makeMeasureSpec(activity.resources.displayMetrics.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        content.layout(0, 0, content.measuredWidth, content.measuredHeight)
        for (root in roots(content)) {
            val tagged = root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
                .firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == SPARKLINE_TAG } ?: continue
            val whole = Bitmap.createBitmap(root.view.width, root.view.height, Bitmap.Config.ARGB_8888)
            root.view.draw(Canvas(whole))
            val at = tagged.boundsInRoot
            return Bitmap.createBitmap(
                whole, at.left.roundToInt(), at.top.roundToInt(), at.width.roundToInt(), at.height.roundToInt(),
            )
        }
        return null
    }

    private fun Bitmap.column(x: Int) = (0 until height).map { getPixel(x, it) }
    private fun Bitmap.solid(color: Int) =
        (0 until width).sumOf { x -> column(x).count { it == (color or OPAQUE) } }

    @Test fun aRisingHistoryIsDrawnInTheGainColourInItsPlace() {
        records = history(0 to 100.0, 1 to 150.0, 2 to 200.0, 5 to 300.0, 6 to 400.0)
        val image = sparkline()!!
        assertEquals(kit.dp(42), image.width)
        assertEquals(kit.dp(24), image.height)
        assertTrue("A line in the gain colour", image.solid(theme.positiveText) > MIN_LINE_PIXELS)
        assertEquals("No loss colour", 0, image.solid(theme.negativeText))
    }

    @Test fun aFallingHistoryIsDrawnInTheLossColourWithShadingBelowTheLine() {
        records = history(0 to 400.0, 1 to 350.0, 2 to 300.0, 5 to 150.0, 6 to 100.0)
        val image = sparkline()!!
        assertTrue("A line in the loss colour", image.solid(theme.negativeText) > MIN_LINE_PIXELS)
        // Day 1 is at x = 2dp + 1/6 of the width less 4dp; its value is 1/6 of the way down.
        val x = kit.dp(2) + (image.width - 2 * kit.dp(2)) / 6
        val above = Color.alpha(image.getPixel(x, kit.dp(1)))
        val below = Color.alpha(image.getPixel(x, image.height * 5 / 9))
        assertEquals("Nothing above the line", 0, above)
        assertTrue("Shading below the line, fading down: $below", below in MIN_SHADE..MAX_SHADE)
        assertClose(theme.negativeText and RGB, image.getPixel(x, image.height * 5 / 9) and RGB, RGB_TOLERANCE)
    }

    @Test fun aMissingDayBreaksTheLineAndItsShading() {
        records = history(0 to 400.0, 1 to 350.0, 2 to 300.0, 5 to 150.0, 6 to 100.0)
        val image = sparkline()!!
        val inset = kit.dp(2)
        val step = (image.width - 2 * inset) / 6.0
        // Between day 2 and day 5, clear of the line's round ends.
        val from = (inset + 2 * step + kit.dp(2)).toInt()
        val to = (inset + 5 * step - kit.dp(2)).toInt()
        for (x in from..to) assertTrue("Column $x is empty", image.column(x).all { Color.alpha(it) == 0 })
        val beforeGap = (inset + step).toInt()
        assertTrue("Drawn before the gap", image.column(beforeGap).any { Color.alpha(it) > 0 })
    }

    @Test fun aFlatHistoryIsALevelLineInTheMutedColour() {
        records = history(0 to 250.0, 1 to 250.0, 2 to 250.0)
        val image = sparkline()!!
        val middle = image.width / 2
        val rows = (0 until image.height).filter { y -> image.getPixel(middle, y) == (theme.muted or OPAQUE) }
        assertTrue("A line in the muted colour", rows.isNotEmpty())
        assertEquals("Across the middle", image.height / 2.0, rows.average(), 1.0)
    }

    @Test fun noSparklineWhenItWouldSayNothing() {
        records = history(0 to 100.0, 1 to 150.0)
        hidden = true
        assertNull("Hidden amounts", sparkline())
        hidden = false
        records = history(0 to 100.0)
        assertNull("One observation", sparkline())
        records = listOf(
            BalanceHistory.Record(DAY_ZERO * DAY + 1000, 100.0, 1.0),
            BalanceHistory.Record(DAY_ZERO * DAY + 2000, 120.0, 1.0),
        )
        assertNull("Two observations on one day", sparkline())
    }

    @Config(qualifiers = "w393dp-h852dp-xxhdpi")
    @Test
    fun noSparklineOnANarrowScreen() {
        records = history(0 to 100.0, 1 to 150.0, 2 to 200.0)
        assertNull(sparkline())
    }

    private fun assertClose(expected: Int, actual: Int, tolerance: Int) {
        for (shift in intArrayOf(16, 8, 0)) {
            val e = expected shr shift and 0xff
            val a = actual shr shift and 0xff
            assertTrue("Channel ${Integer.toHexString(e)} vs ${Integer.toHexString(a)}", abs(e - a) <= tolerance)
        }
    }

    private companion object {
        const val DAY = 86_400_000L

        /** 2025-10-09. */
        const val DAY_ZERO = 20_370L
        const val OPAQUE = 0xff shl 24
        const val RGB = 0xffffff

        const val MIN_LINE_PIXELS = 20

        /** The shading starts at 40% opacity at the top and fades to none at the bottom. */
        const val MIN_SHADE = 0x10
        const val MAX_SHADE = 0x50
        const val RGB_TOLERANCE = 24
    }
}
