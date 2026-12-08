package com.coinfolio.portfolio

import android.graphics.drawable.RippleDrawable
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ListView
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel
import java.time.Duration
import java.util.function.IntFunction
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A coin row under a finger, as the home page lays it out: put down, the row shows it is pressed (its ripple) and
 * shrinks a little; lifted, it grows back and opens its coin; a finger that slides off and is cancelled opens nothing.
 * What a screen reader says of the row is said by the row itself.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class CoinRowTouchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val model = PortfolioViewModel(SavedStateHandle(), AppContainer.of(activity).settings)
        .apply { sort = PortfolioAnalytics.SORT_SHARE }
    private val buys = listOf(
        Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0),
        Portfolio.Purchase("p2", "ethereum", 2.0, 3000.0, "2025-10-01", 6000.0),
    )
    private val quotes = mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0)
    private val opened = mutableListOf<String>()

    @Before fun start() {
        I18n.use(false)
        motion.start()
    }

    @After fun close() {
        motion.stop()
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    private fun rows(kit: ViewKit) = PortfolioRows(activity, kit, motion, object : PortfolioRows.Host {
        override fun amountsHidden() = false
        override fun ledgerReady() = true
        override fun snapshot(): PortfolioAnalytics.Snapshot =
            PortfolioAnalytics.calculate(Portfolio.holdings(buys), quotes, emptyMap())
        override fun model() = model
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun quotes() = quotes
        override fun history(coin: String): BalanceRecorder.AssetHistoryState? = null
        override fun privateMessage(message: String) = message
        override fun list(): ListView? = null
        override fun showRows(count: Int, makeRow: IntFunction<View>) = Unit
        override fun screenRoot(): View = activity.window.decorView
        override fun scrollIdle() = true
        override fun openAsset(coin: String) { opened += coin }
        override fun render() = Unit
    })

    /** The rows on screen; the first, Bitcoin (the larger share), is returned. */
    private fun firstRow(): View {
        val kit = ViewKit(activity, motion, CoinLogoLoader(activity).apply { close() }) { false }
            .apply { setPalette(AuroraTheme.light()) }
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(column)
        rows(kit).addTo(column)
        settle()
        return views(column).single { it.contentDescription?.startsWith("Позиция 1.") == true }
    }

    private fun views(view: View): List<View> {
        val group = view as? ViewGroup ?: return listOf(view)
        return listOf(view) + (0 until group.childCount).flatMap { views(group.getChildAt(it)) }
    }

    /** Runs what is due, with the clock moved on so the row's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** A finger [action] at ([x], [y]) in the window, as the screen sends it. */
    private fun touch(action: Int, x: Float, y: Float) {
        val at = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(at, at, action, x, y, 0)
        activity.window.decorView.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun centre(row: View): Pair<Float, Float> {
        val at = IntArray(2).also { row.getLocationInWindow(it) }
        return at[0] + row.width / 2f to at[1] + row.height / 2f
    }

    @Test
    fun aTapPressesTheRowAndOpensItsCoin() {
        val row = firstRow()
        assertTrue("the row shows a press with a ripple", row.background is RippleDrawable)
        assertTrue("a screen reader can focus the row", row.isFocusable)
        assertTrue(row.contentDescription.toString().endsWith(". Открыть актив"))
        val (x, y) = centre(row)

        touch(MotionEvent.ACTION_DOWN, x, y)
        settle()
        assertTrue("held, the row is pressed", row.isPressed)
        assertEquals("held, the row shrinks", PRESSED_SCALE, row.scaleX, 0f)

        touch(MotionEvent.ACTION_UP, x, y)
        settle()
        assertFalse(row.isPressed)
        assertEquals("lifted, the row grows back", 1f, row.scaleX, 0f)
        assertEquals(listOf("bitcoin"), opened)
    }

    @Test
    fun aCancelledTouchOpensNothing() {
        val row = firstRow()
        val (x, y) = centre(row)

        touch(MotionEvent.ACTION_DOWN, x, y)
        settle()
        touch(MotionEvent.ACTION_CANCEL, x, y)
        settle()
        assertFalse(row.isPressed)
        assertEquals(1f, row.scaleX, 0f)
        assertEquals(emptyList<String>(), opened)
    }

    private companion object {
        const val PRESSED_SCALE = .97f
        const val SETTLE_STEPS = 10
        const val STEP_MS = 50L
    }
}
