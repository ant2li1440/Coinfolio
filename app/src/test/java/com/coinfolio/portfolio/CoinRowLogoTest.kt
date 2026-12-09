package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.kit.DrawnRow
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.function.IntFunction
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
 * A coin row's sign as the logo comes: the coin's letter on its disc while there is no logo (PortfolioRowsLookTest
 * draws it), and once the logo is loaded the logo alone over the whole disc, said as «Логотип …».
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the logo's pixels can be found
class CoinRowLogoTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val model = PortfolioViewModel(SavedStateHandle(), AppContainer.of(activity).settings)
        .apply { sort = PortfolioAnalytics.SORT_SHARE }
    private val buys = listOf(Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0))
    private val quotes = mapOf("bitcoin" to 68400.0)

    /** In Russian, as the app starts: the logo is said «Логотип …». */
    @Before fun russian() = I18n.use(false)

    @After fun close() {
        I18n.use(false)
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
        override fun list(): RowsList? = null
        override fun showRows(count: Int, makeRow: IntFunction<DrawnRow>) = Unit
        override fun screenRoot(): View? = null
        override fun scrollIdle() = true
        override fun openAsset(coin: String) = Unit
        override fun render() = Unit
    })

    /** The row of Bitcoin, with its logo from [logos], on screen. */
    private fun shown(logos: CoinLogoLoader): View {
        val kit = ViewKit(activity, motion, logos) { false }.apply { setPalette(AuroraTheme.light()) }
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(column)
        rows(kit).addTo(column)
        settle()
        return column
    }

    /** Runs what is due, with the clock moved on so the row's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The whole window, drawn as it is on screen. */
    private fun drawn(): Bitmap {
        val root = activity.window.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, root.width, root.height)
        shadowOf(Looper.getMainLooper()).idle()
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    /** Where [picture] has the logo's colour, or null when it has none. */
    private fun logoBounds(picture: Bitmap): Rect? {
        var bounds: Rect? = null
        for (y in 0 until picture.height) for (x in 0 until picture.width) {
            if (picture.getPixel(x, y) != LOGO) continue
            bounds = bounds?.apply { union(x, y) } ?: Rect(x, y, x + 1, y + 1)
        }
        return bounds?.apply { right += 1; bottom += 1 }
    }

    @Test
    fun withoutALogoTheRowShowsNone() {
        val logos = CoinLogoLoader(activity).apply { close() }
        val column = shown(logos)

        assertFalse("Логотип Bitcoin" in UiNodes.descriptions(column))
        assertEquals(null, logoBounds(drawn()))
    }

    @Test
    fun aLoadedLogoCoversTheWholeDiscAndIsSaid() {
        // The logo as the loader keeps it after a download: in its cache on disk, so no network is needed.
        val cache = File(activity.cacheDir, "coinfolio-logos-v1").apply { mkdirs() }
        val logo = Bitmap.createBitmap(LOGO_PIXELS, LOGO_PIXELS, Bitmap.Config.ARGB_8888).apply { eraseColor(LOGO) }
        FileOutputStream(File(cache, "bitcoin.img")).use { logo.compress(Bitmap.CompressFormat.PNG, FULL, it) }
        val logos = CoinLogoLoader(activity)
        try {
            val column = shown(logos)
            var waited = 0
            while ("Логотип Bitcoin" !in UiNodes.descriptions(column) && waited < WAIT_STEPS) {
                Thread.sleep(STEP_MS)
                settle()
                waited++
            }
            assertTrue("the logo is said", "Логотип Bitcoin" in UiNodes.descriptions(column))

            val picture = drawn()
            val bounds = logoBounds(picture)
            assertNotNull("the logo is drawn", bounds)
            val disc = (DISC_DP * activity.resources.displayMetrics.density).toInt()
            assertTrue("the logo is as wide as the disc: $bounds", bounds!!.width() in disc - EDGE..disc)
            assertTrue("the logo is as tall as the disc: $bounds", bounds.height() in disc - EDGE..disc)
            // Nothing over the logo: every pixel inside its disc has the logo's colour (the letter is gone).
            val radius = bounds.width() / 2.0 - EDGE
            val (centerX, centerY) = bounds.exactCenterX() to bounds.exactCenterY()
            val covered = (bounds.top until bounds.bottom)
                .flatMap { y -> (bounds.left until bounds.right).map { x -> x to y } }
                .filter { (x, y) -> Math.hypot(x + .5 - centerX, y + .5 - centerY) <= radius }
            assertTrue(covered.isNotEmpty())
            assertEquals(emptyList<Pair<Int, Int>>(), covered.filter { (x, y) -> picture.getPixel(x, y) != LOGO })
        } finally {
            logos.close()
        }
    }

    private companion object {
        val LOGO = Color.rgb(255, 0, 255)
        const val LOGO_PIXELS = 64
        const val FULL = 100
        const val DISC_DP = 32
        const val EDGE = 3
        const val SETTLE_STEPS = 10
        const val STEP_MS = 50L
        const val WAIT_STEPS = 100
    }
}
