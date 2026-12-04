package com.coinfolio.portfolio

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModelProvider
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.analytics.AnalyticsViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** «Аналитика»: the page before and after the ledger loads, updates in place and preparing it ahead. */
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
    private val charts = mutableListOf<LinearLayout>()
    private val buys = listOf(Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0))
    private val snapshot =
        PortfolioAnalytics.calculate(Portfolio.holdings(buys), mapOf("bitcoin" to 68400.0), emptyMap())
    private val model = ViewModelProvider(activity)[AnalyticsViewModel::class.java]

    private val page = AnalyticsPage(activity, kit, CoinLogoLoader(activity), Handler(Looper.getMainLooper()),
        object : AnalyticsPage.Host {
            override fun ledgerReady() = ready
            override fun amountsHidden() = false
            override fun snapshot() = snapshot
            override fun model() = model
            override fun asset(coin: String) = Portfolio.asset(coin)
            override fun portfolioAllTime(): PerformanceSeries.Frame? = null
            override fun showing() = showing
            override fun home() = home
            override fun touching() = touching
            override fun eye() = View(activity)
            override fun addChart(panel: LinearLayout) { charts += panel }
            override fun openAsset(coin: String) {}
        })

    @Before fun english() = I18n.use(false)

    /**
     * The activity goes and its pending Compose frames run: a frame left scheduled at the end of a test
     * keeps the next Compose test in this JVM from ever going idle.
     */
    @After fun close() {
        controller.pause().stop().destroy()
        idleFor(500)
    }

    private fun views(v: View, out: MutableList<View> = mutableListOf()): MutableList<View> {
        out += v
        if (v is ViewGroup) for (i in 0 until v.childCount) views(v.getChildAt(i), out)
        return out
    }

    private fun texts(v: View) = views(v).filterIsInstance<TextView>().map { it.text.toString() }

    private fun shown(): LinearLayout {
        val content = LinearLayout(activity)
        activity.setContentView(content)
        page.render(content)
        return content
    }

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
        assertEquals(4, content.childCount)
        assertSame(compose.summary, content.getChildAt(1))
        assertEquals(listOf("История портфеля"), texts(content.getChildAt(2)))
        assertSame("The chart goes under its title", content.getChildAt(2), charts.single())
        assertSame(compose.details, content.getChildAt(3))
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
        activity.setContentView(LinearLayout(activity))   // the window's lifecycle owners, as in MainActivity
        val before = decor().childCount
        touching = true
        page.scheduleWarm()
        idleFor(AnalyticsPage.WARM_DELAY)
        assertFalse("Not while a finger is on the screen", page.warmed())
        touching = false
        idleFor(AnalyticsPage.WARM_RETRY)
        assertTrue(page.warmed())
        assertEquals("An invisible holder", before + 1, decor().childCount)
        val holder = decor().getChildAt(before)
        assertEquals(View.INVISIBLE, holder.visibility)
        assertSame(page.analyticsHost().summary, (holder as ViewGroup).getChildAt(0))
        page.reset()
        assertFalse(page.warmed())
        assertEquals("Another account drops the prepared screen", before, decor().childCount)
        assertNull(page.analyticsHost().summary.parent)
    }

    @Test fun nothingIsPreparedAwayFromHome() {
        home = false
        page.scheduleWarm()
        idleFor(AnalyticsPage.WARM_DELAY)
        assertFalse(page.warmed())
    }
}
