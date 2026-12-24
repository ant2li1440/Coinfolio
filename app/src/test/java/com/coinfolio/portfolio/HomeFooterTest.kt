package com.coinfolio.portfolio

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.ExchangeKeys
import com.coinfolio.portfolio.domain.BalanceHistory
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.portfolio.SPARKLINE_TAG
import com.google.firebase.FirebaseApp
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * What the sections under the coins on the home page do, in the real MainActivity with the fixture's portfolio
 * (Dogecoin sold out) and a connected Binance: «Показать» opens the sold coins and «Свернуть» folds them, a sold
 * coin opens its operations, the exchange opens «Биржи», and with the amounts hidden no sum is said; with no
 * exchange connected there is no «Биржи». Under a long portfolio's list (more than twelve coins) the sections come
 * after the last coin and work the same, also when the coin rows have their sparklines, and the list keeps its place
 * when the page is drawn anew while it is scrolled.
 *
 * The window is in touch mode, as on a phone in a hand. Robolectric's window starts out of it, as with a keyboard:
 * there the list's restored place (TabMemory) is also its selected row, and every later layout, such as a coin
 * logo arriving from the network in CI, brought the list back to that row while the test scrolled it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HomeFooterTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
    }

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The home page with the sold coins [opened] or folded and the amounts [hidden] or shown. */
    private fun home(opened: Boolean, hidden: Boolean = false): View {
        (fixture.invoke("others") as OtherAssetsScreen).setClosedExpanded(opened)
        fixture.set("balancesHidden", hidden)
        fixture.set("selectedSection", "portfolio")
        fixture.set("selectedCoinId", null)
        fixture.invoke("render")
        idle()
        return page()
    }

    /** The page drawn now: its parts, or a long portfolio's list with the page's parts on top. */
    private fun page() = fixture.get("pageView") as View

    private fun texts(root: View) = UiNodes.texts(root).map { it.value }

    /** The control described as starting with [start], or null. */
    private fun control(root: View, start: String) = UiNodes.all(root).firstOrNull { it.description.startsWith(start) }

    /**
     * Taps the link that says [text], a tappable TextView or a tappable Compose text alike (it has no description:
     * a screen reader says its text); false when there is none.
     */
    private fun tapLink(view: View, text: String): Boolean = when {
        view is ViewRootForTest && tapComposed(view, text) -> true
        view is TextView -> view.isClickable && view.text.toString() == text && view.performClick()
        view is ViewGroup -> (0 until view.childCount).any { tapLink(view.getChildAt(it), text) }
        else -> false
    }

    /** Taps the link [text] that [root]'s own composition draws; Views it holds are looked into by [tapLink]. */
    private fun tapComposed(root: ViewRootForTest, text: String): Boolean =
        root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).firstNotNullOfOrNull {
            val said = it.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ")
            it.config.getOrNull(SemanticsActions.OnClick)?.action?.takeIf { said == text }
        }?.invoke() == true

    @Test fun showOpensTheSoldCoinsAndCollapseFoldsThem() {
        val folded = home(opened = false)
        assertTrue(texts(folded).contains("Проданные монеты"))
        assertNull("Folded: no sold coin", control(folded, SOLD))
        assertTrue("«Показать · 1» is a link", tapLink(folded, "Показать · 1"))
        idle()
        val opened = page()
        assertNotNull("Opened: the sold coin", control(opened, SOLD))
        assertTrue(texts(opened).contains("Свернуть"))
        assertTrue("«Свернуть» is a link", tapLink(opened, "Свернуть"))
        idle()
        assertNull("Folded again", control(page(), SOLD))
    }

    @Test fun aSoldCoinOpensItsOperations() {
        val coin = control(home(opened = true), SOLD)!!
        assertEquals("Dogecoin: продана, результат +\$420,00. Открыть операции", coin.description)
        assertTrue(coin.click())
        idle()
        assertEquals("dogecoin", fixture.get("selectedCoinId"))
    }

    @Test fun theExchangeOpensItsPage() {
        val exchange = control(home(opened = false), "Binance: ")!!
        assertTrue(exchange.description, exchange.description.startsWith("Binance: \$"))
        assertTrue(exchange.click())
        idle()
        assertEquals("The page of that exchange alone", "exchange/binance", fixture.get("selectedSection"))
    }

    /** With no exchange connected there is no «Биржи» under the coins: the sold coins are the last section. */
    @Test fun withoutAConnectedExchangeThereIsNoExchangesSection() {
        ExchangeKeys.delete(RuntimeEnvironment.getApplication(), "binance")
        val root = home(opened = true)
        assertTrue(texts(root).contains("Проданные монеты"))
        assertNotNull("The sold coin", control(root, SOLD))
        assertFalse("No «Биржи»", texts(root).contains("Биржи"))
        assertNull("No exchange row", control(root, "Binance: "))
    }

    @Test fun withTheAmountsHiddenNoSumIsSaid() {
        val root = home(opened = true, hidden = true)
        val coin = control(root, SOLD)!!
        assertEquals("Dogecoin: продана, результат ••••. Открыть операции", coin.description)
        assertTrue(texts(root).contains("продано ••••"))
        val exchange = control(root, "Binance: ")!!
        assertFalse(exchange.description, exchange.description.contains("$"))
        assertTrue(exchange.description.startsWith("Binance: ••••. "))
    }

    /** The list on screen now: a page drawn anew has a new one. */
    private fun list() = fixture.get("rowsList") as RowsList

    /**
     * The long portfolio's list, scrolled to its end: the sections under the last coin. Prices or a history
     * arriving can draw the page anew while it scrolls, and the new list starts where the old one was; so each
     * step scrolls the list on screen, never the one the page had before.
     */
    private fun end(): View {
        var steps = 0
        while (list().lastShown() < list().count() - 1 && steps++ < SCROLL_STEPS) {
            list().scrollBy(list().view().height)
            idle()
        }
        return list().view()
    }

    /** Draws the page anew, as prices or a history arriving in the background have it drawn. */
    private fun drawnAnew() {
        fixture.invoke("requestRender")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RenderQueue.MERGE_MS * 2))
        idle()
    }

    /**
     * A long portfolio's list drawn anew while it is scrolled (prices or a history came): the new list starts at
     * the coin and the place the old one was at, and scrolls on to its end, with the sections under the last coin.
     */
    @Test fun aLongListDrawnAnewWhileScrolledKeepsItsPlace() {
        @Suppress("UNCHECKED_CAST")
        val buys = fixture.get("purchases") as MutableList<Portfolio.Purchase>
        for ((i, coin) in MORE.withIndex()) buys += Portfolio.Purchase("m$i", coin, 1.0, 10.0, "2026-01-05", 10.0)
        home(opened = false)
        list().scrollBy(list().view().height / 2)
        idle()
        val before = list()
        val first = before.firstShown()
        val top = before.firstTop()
        assertTrue("Scrolled into the list", first > 0 || top < 0)
        drawnAnew()
        assertNotSame("The page has a new list", before, list())
        assertEquals("At the same row", first, list().firstShown())
        assertEquals("At the same place in it", top, list().firstTop())
        assertTrue("Under the last coin", texts(end()).contains("Проданные монеты"))
    }

    @Test fun underALongPortfolioTheSectionsFollowItsList() {
        @Suppress("UNCHECKED_CAST")
        val buys = fixture.get("purchases") as MutableList<Portfolio.Purchase>
        for ((i, coin) in MORE.withIndex()) buys += Portfolio.Purchase("m$i", coin, 1.0, 10.0, "2026-01-05", 10.0)
        home(opened = false)
        val list = end()
        assertTrue("Under the last coin", texts(list).contains("Проданные монеты"))
        assertEquals("The sections are the list's last item", list().count() - 1, list().lastShown())
        assertNotNull(control(list, "Binance: "))
        assertTrue("«Показать · 1» is a link", tapLink(list, "Показать · 1"))
        idle()
        val coin = control(end(), SOLD)!!
        assertTrue(coin.click())
        idle()
        assertEquals("dogecoin", fixture.get("selectedCoinId"))
    }

    /**
     * A long portfolio's list scrolled to its end stays there when it is laid out again, as when a coin's logo or
     * a price arrives and its row asks for a new layout: the sections are still under the last coin.
     */
    @Test fun aListScrolledToItsEndStaysThereWhenLaidOutAgain() {
        @Suppress("UNCHECKED_CAST")
        val buys = fixture.get("purchases") as MutableList<Portfolio.Purchase>
        for ((i, coin) in MORE.withIndex()) buys += Portfolio.Purchase("m$i", coin, 1.0, 10.0, "2026-01-05", 10.0)
        home(opened = false)
        val list = end()
        assertTrue("A phone in a hand: in touch mode", list.isInTouchMode)
        val first = list().firstShown()
        val top = list().firstTop()
        list.requestLayout()
        idle()
        assertEquals("At the same row", first, list().firstShown())
        assertEquals("At the same place in it", top, list().firstTop())
        assertTrue("Under the last coin", texts(list().view()).contains("Проданные монеты"))
    }

    /**
     * On a phone 430dp wide each coin row of a long portfolio has its sparkline, drawn by Compose: the list scrolls
     * to its end, the rows it brings in have their sparklines, and the sections are under the last coin. (A row put
     * into a slot the list recycled failed: «Composed into the View which doesn't propagate ViewTreeLifecycleOwner».)
     */
    @Test
    @Config(qualifiers = "w430dp-h900dp")
    fun aLongPortfolioWithSparklinesScrollsToItsEnd() {
        @Suppress("UNCHECKED_CAST")
        val buys = fixture.get("purchases") as MutableList<Portfolio.Purchase>
        for ((i, coin) in MORE.withIndex()) buys += Portfolio.Purchase("m$i", coin, 1.0, 10.0, "2026-01-05", 10.0)
        val recorder = fixture.invoke("recorder") as BalanceRecorder
        val days = listOf(
            BalanceHistory.Record(FIRST_DAY, 10.0, 10.0),
            BalanceHistory.Record(FIRST_DAY + DAY_MS, 11.0, 10.0),
        )
        for (coin in buys.map { it.coin }.distinct()) recorder.forAsset(coin)?.records = days
        home(opened = false)
        val list = end()
        val rows = UiNodes.all(list).filter { it.description.startsWith("Позиция ") }
        assertTrue("Coin rows on screen", rows.isNotEmpty())
        val sparklines = UiNodes.tagged(list, SPARKLINE_TAG)
        // A row cut by the list's top edge may show none of its sparkline; each row below it shows its own.
        val whole = rows.filter { it.bounds.top > UiNodes.screenBounds(list).top }
        assertTrue("Whole rows on screen", whole.isNotEmpty())
        assertTrue("Each with its sparkline", whole.all { row -> sparklines.any { row.bounds.contains(it) } })
        assertTrue("Under the last coin", texts(list).contains("Проданные монеты"))
    }

    private companion object {
        const val DRAIN_MS = 500L
        const val FIRST_DAY = 1_767_571_200_000L // 2026-01-05
        const val DAY_MS = 86_400_000L
        const val SCROLL_STEPS = 20
        const val SOLD = "Dogecoin: продана"

        /** Ten more coins: with the fixture's seven, the home page lists them in a list of rows. */
        val MORE = listOf(
            "tether", "binancecoin", "ripple", "usd-coin", "cardano",
            "tron", "avalanche-2", "polkadot", "sui", "litecoin",
        )
    }
}
