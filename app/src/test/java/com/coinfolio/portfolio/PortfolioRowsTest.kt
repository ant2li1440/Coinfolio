package com.coinfolio.portfolio

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.activity.ComponentActivity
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The home asset rows: order, texts, hidden amounts, search, sort and the long-list switch. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PortfolioRowsTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { hidden }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val model = PortfolioViewModel(SavedStateHandle(), AppContainer.of(activity).settings)
    private var hidden = false
    private var ready = true
    private var renders = 0
    private val opened = mutableListOf<String>()
    private val listed = mutableListOf<Int>()
    private var buys = listOf(
        Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0),
        Portfolio.Purchase("p2", "ethereum", 2.0, 3000.0, "2025-10-01", 6000.0),
    )
    private var quotes = mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0)

    private val rows = PortfolioRows(activity, kit, motion, object : PortfolioRows.Host {
        override fun amountsHidden() = hidden
        override fun ledgerReady() = ready
        override fun snapshot(): PortfolioAnalytics.Snapshot =
            PortfolioAnalytics.calculate(Portfolio.holdings(buys), quotes, emptyMap())
        override fun model() = model
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun quotes() = quotes
        override fun history(coin: String): BalanceRecorder.AssetHistoryState? = null
        override fun privateMessage(message: String) = message
        override fun list(): ListView? = null
        override fun showRows(count: Int, makeRow: IntFunction<View>) { listed += count }
        override fun screenRoot(): View? = null
        override fun scrollIdle() = true
        override fun openAsset(coin: String) { opened += coin }
        override fun render() { renders++ }
    })

    @Before fun russian() {
        I18n.use(false)
        model.sort = PortfolioAnalytics.SORT_SHARE
    }

    private fun views(v: View, out: MutableList<View> = mutableListOf()): MutableList<View> {
        out += v
        if (v is ViewGroup) for (i in 0 until v.childCount) views(v.getChildAt(i), out)
        return out
    }

    private fun shown(): LinearLayout {
        val content = LinearLayout(activity)
        rows.addTo(content)
        return content
    }

    private fun descriptions(v: View) = views(v).mapNotNull { it.contentDescription?.toString() }
        .filter { it.startsWith("Позиция ") }

    private fun texts(v: View) = views(v).filterIsInstance<TextView>().map { it.text.toString() }

    /** The texts [v] shows on screen, from TextViews and Compose alike: Compose draws a note only on screen. */
    private fun shownTexts(v: View): List<String> {
        activity.setContentView(v)
        shadowOf(Looper.getMainLooper()).idle()
        return UiNodes.texts(v).map { it.value }
    }

    /** What was put on screen goes, and what it left scheduled runs (see HomeSummaryTest). */
    @After fun drain() {
        activity.setContentView(View(activity))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    @Test fun rowsAreOrderedByShareWithValueAndResult() {
        val content = shown()
        val lines = descriptions(content)
        assertEquals(2, lines.size)
        assertEquals("Позиция 1. Bitcoin, BTC. Стоимость " + Formats.money(34200.0) + ". Результат "
            + Formats.signedMoney(4200.0) + ". Открыть актив", lines[0])
        assertTrue(lines[1].startsWith("Позиция 2. Ethereum, ETH. Стоимость " + Formats.money(6280.0)))
        assertTrue(texts(content).contains(Formats.signedMoney(4200.0) + " · " + Formats.signedPercent(14.0)))
        views(content).first { it.contentDescription?.startsWith("Позиция 2.") == true }.performClick()
        assertEquals(listOf("ethereum"), opened)
    }

    @Test fun hiddenAmountsLoadingAndAnEmptySearch() {
        hidden = true
        assertFalse(texts(shown()).any { it.contains("34") || it.contains("68") })
        hidden = false
        ready = false
        assertEquals(listOf("Загружаем портфель…"), shownTexts(shown()))
        ready = true
        model.query = "zzz"
        assertEquals(listOf(PortfolioViewModel.emptyMessage("zzz")), shownTexts(shown()))
    }

    @Test fun anotherSortRedrawsAndTheSameOneDoesNot() {
        rows.selectSort(PortfolioAnalytics.SORT_SHARE)
        assertEquals(0, renders)
        rows.selectSort(PortfolioAnalytics.SORT_RANK)
        assertEquals(PortfolioAnalytics.SORT_RANK, model.sort)
        assertEquals(1, renders)
    }

    @Test fun aLongPortfolioGoesToTheList() {
        val coins = Portfolio.ASSETS.take(13).map { it.id }
        buys = coins.mapIndexed { i, coin -> Portfolio.Purchase("p$i", coin, 1.0, 1.0, "2025-10-01", 1.0) }
        quotes = coins.associateWith { 2.0 }
        val content = shown()
        assertEquals(listOf(13), listed)
        assertTrue("No rows in the column", descriptions(content).isEmpty())
    }

    private companion object {
        const val DRAIN_MS = 500L
    }
}
