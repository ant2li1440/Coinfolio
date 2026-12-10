package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.ViewModelProvider
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.analytics.AnalyticsViewModel
import com.coinfolio.portfolio.ui.kit.EyeLook
import com.coinfolio.portfolio.ui.kit.HeadingEye
import com.coinfolio.portfolio.ui.kit.PageColumnView
import com.coinfolio.portfolio.ui.kit.PagePart
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * «Аналитика»: the page before and after the ledger loads, updates in place, preparing it ahead, and the coins'
 * logos in its coin table.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AnalyticsPageTest {
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private var ready = true
    private var showing = true
    private var home = true
    private var touching = false
    private val charts = mutableListOf<PagePart>()
    private val buys = listOf(Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0))
    private val snapshot =
        PortfolioAnalytics.calculate(Portfolio.holdings(buys), mapOf("bitcoin" to 68400.0), emptyMap())
    private val model = ViewModelProvider(activity)[AnalyticsViewModel::class.java]

    /** Where the page's coin table takes the coins' logos from; set before the page is first used. */
    private var logos = CoinLogoLoader(activity)

    private val page by lazy {
        AnalyticsPage(activity, kit, logos, MainTimers(activity), object : AnalyticsPage.Host {
            override fun ledgerReady() = ready
            override fun amountsHidden() = false
            override fun snapshot() = snapshot
            override fun model() = model
            override fun asset(coin: String) = Portfolio.asset(coin)
            override fun portfolioAllTime(): PerformanceSeries.Frame? = null
            override fun showing() = showing
            override fun home() = home
            override fun touching() = touching
            override fun eye() = HeadingEye(EyeLook(false, false, 0)) {}
            override fun history(title: String, top: Int): PagePart = object : PagePart {
                @Composable
                override fun Content() = BasicText(title)
            }.also { charts += it }
            override fun openAsset(coin: String) {}
        })
    }

    @Before fun english() = I18n.use(false)

    /**
     * The activity goes and its pending Compose frames run: a frame left scheduled at the end of a test
     * keeps the next Compose test in this JVM from ever going idle.
     */
    @After fun close() {
        controller.pause().stop().destroy()
        idleFor(500)
        logos.close()
    }

    /** The texts under [v] in drawing order, whether a TextView or Compose shows them. */
    private fun texts(v: View): List<String> {
        shadowOf(Looper.getMainLooper()).idle()
        return UiNodes.texts(v).map { it.value }
    }

    /** The page as the frame draws it: its parts in one Compose view, a new one each time it is drawn. */
    private fun shown(): PageColumnView {
        val parts = mutableListOf<PagePart>()
        page.addTo(parts)
        val view = PageColumnView(activity, parts, Rect(), ScrollState(0))
        activity.setContentView(view)
        shadowOf(Looper.getMainLooper()).idle()
        drawn = view
        return view
    }

    /** The page last drawn by [shown]. */
    private var drawn: View? = null

    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun decor() = activity.window.decorView as ViewGroup

    @Test fun beforeTheLedgerLoadsOnlyTheTitleAndAWaitAreShown() {
        ready = false
        val content = shown()
        assertEquals(listOf("Аналитика", "Загружаем портфель…"), texts(content))
        assertTrue(charts.isEmpty())
        assertFalse(page.refreshInPlace())
    }

    @Test fun theSummaryChartAndDetailsFollowTheTitle() {
        val content = shown()
        val compose = page.analyticsHost()
        assertEquals(4, content.parts.size)
        assertSame(compose.summary, content.parts[1])
        assertSame("The history goes between them", charts.single(), content.parts[2])
        assertTrue("Under its title", "История портфеля" in texts(content))
        assertSame(compose.details, content.parts[3])
    }

    @Test fun newQuotesUpdateTheShownPageInPlaceOnly() {
        assertFalse("Nothing is shown yet", page.refreshInPlace())
        shown()
        assertTrue(page.analyticsHost().isShowing)
        assertTrue(page.refreshInPlace())
        showing = false
        assertFalse("Another tab is rebuilt as usual", page.refreshInPlace())
    }

    @Test fun theHomeScreenPreparesTheComposeScreenAheadOnce() {
        activity.setContentView(LinearLayout(activity)) // the window's lifecycle owners, as in MainActivity
        val before = decor().childCount
        touching = true
        page.scheduleWarm()
        idleFor(AnalyticsPage.WARM_DELAY)
        assertFalse("Not while a finger is on the screen", page.warmed())
        touching = false
        idleFor(AnalyticsPage.WARM_RETRY)
        assertTrue(page.warmed())
        assertEquals("An invisible holder", before + 1, decor().childCount)
        val holder = decor().getChildAt(before) as ViewGroup
        assertEquals(View.INVISIBLE, holder.visibility)
        assertEquals("The summary and details composed in it", 1, holder.childCount)
        assertTrue(holder.getChildAt(0) is ComposeView)
        assertFalse("Composed ahead is not the page shown", page.analyticsHost().isShowing)
        page.reset()
        assertFalse(page.warmed())
        assertEquals("Another account drops the prepared screen", before, decor().childCount)
        assertEquals(0, holder.childCount)
    }

    @Test fun thePageShownTakesOverFromWhatWasComposedAhead() {
        activity.setContentView(LinearLayout(activity))
        val before = decor().childCount
        page.scheduleWarm()
        idleFor(AnalyticsPage.WARM_DELAY)
        assertTrue(page.warmed())
        val holder = decor().getChildAt(before) as ViewGroup
        assertEquals(1, holder.childCount)
        shown()
        assertEquals("What was composed ahead leaves the window", 0, holder.childCount)
        assertTrue(page.analyticsHost().isShowing)
        page.scheduleWarm()
        idleFor(AnalyticsPage.WARM_DELAY)
        assertEquals("Prepared once", 0, holder.childCount)
    }

    @Test fun theBarsGrowOnceAndNotAgainWhenThePageIsDrawnAgain() {
        shown()
        val bar = page.analyticsHost().bars.at(0)
        idleFor(BARS_GROWN)
        val grown = bar.value
        assertTrue("The bar grew", grown > 0f)
        // A period tapped, the chart calculated: the page is drawn again in a new view.
        shown()
        assertSame("The same width goes on", bar, page.analyticsHost().bars.at(0))
        idleFor(FRAME)
        assertEquals("Not grown again from nothing", grown, bar.value, 0f)
    }

    @Test fun barsHiddenWithTheAmountsGrowAgainWhenShown() {
        shown()
        idleFor(BARS_GROWN)
        val grown = page.analyticsHost().bars.at(0)
        val hidden = AnalyticsViewModel.state(snapshot, { coin -> Portfolio.asset(coin) }, true, null)
        page.analyticsHost().update(hidden, kit.palette)
        idleFor(FRAME)
        assertFalse("Hidden, the bar is forgotten", page.analyticsHost().bars.at(0) === grown)
    }

    @Test fun nothingIsPreparedAwayFromHome() {
        home = false
        page.scheduleWarm()
        idleFor(AnalyticsPage.WARM_DELAY)
        assertFalse(page.warmed())
    }

    /** The texts of the page shown, the coin table's among them, with what is due run. */
    private fun details(): List<String> = texts(drawn!!)

    @Test fun theCoinTableShowsTheCoinsLetterWhileItHasNoLogo() {
        logos.close()
        logos = CoinLogoLoader(activity).apply { close() }
        shown()
        assertTrue("₿" in details())
    }

    @Test fun theCoinTableShowsTheLogoInPlaceOfTheLetterOnceItIsLoaded() {
        // The logo as the loader keeps it after a download: in its cache on disk, so no network is needed.
        val cache = File(activity.cacheDir, "coinfolio-logos-v1").apply { mkdirs() }
        val logo = Bitmap.createBitmap(LOGO_PIXELS, LOGO_PIXELS, Bitmap.Config.ARGB_8888)
            .apply { eraseColor(Color.MAGENTA) }
        FileOutputStream(File(cache, "bitcoin.img")).use { logo.compress(Bitmap.CompressFormat.PNG, FULL, it) }
        shown()
        var waited = 0
        while ("₿" in details() && waited < WAIT_STEPS) {
            Thread.sleep(STEP_MS)
            idleFor(STEP_MS)
            waited++
        }
        assertFalse("the letter gives way to the logo", "₿" in details())
        assertTrue("the row is still there", "BTC" in details())
    }

    private companion object {
        const val LOGO_PIXELS = 64
        const val FULL = 100
        const val STEP_MS = 20L
        const val WAIT_STEPS = 250

        /** Long enough for the bars to grow: 340 ms, after 25 ms more for each bar before. */
        const val BARS_GROWN = 1000L

        /** A frame or two. */
        const val FRAME = 50L
    }
}
