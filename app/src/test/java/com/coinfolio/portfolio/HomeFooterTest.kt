package com.coinfolio.portfolio

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import android.widget.TextView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.domain.Portfolio
import com.google.firebase.FirebaseApp
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
 * coin opens its operations, the exchange opens «Биржи», and with the amounts hidden no sum is said. Under a long
 * portfolio's list (more than twelve coins) the sections come after the last coin and work the same.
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
        I18n.use(false)
        OfflineQuotes.install(app)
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
        compose.waitForIdle()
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

    private fun page() = fixture.get("content") as View

    private fun texts(root: View) = UiNodes.texts(root).map { it.value }

    /** The control described as starting with [start], or null. */
    private fun control(root: View, start: String) = UiNodes.all(root).firstOrNull { it.description.startsWith(start) }

    /**
     * Taps the link that says [text], a tappable TextView or a tappable Compose text alike (it has no description:
     * a screen reader says its text); false when there is none.
     */
    private fun tapLink(view: View, text: String): Boolean = when (view) {
        is ViewRootForTest -> view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).firstNotNullOfOrNull {
            val said = it.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ")
            it.config.getOrNull(SemanticsActions.OnClick)?.action?.takeIf { said == text }
        }?.invoke() == true
        is TextView -> view.isClickable && view.text.toString() == text && view.performClick()
        is ViewGroup -> (0 until view.childCount).any { tapLink(view.getChildAt(it), text) }
        else -> false
    }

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
        assertEquals("exchanges", fixture.get("selectedSection"))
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

    /** The long portfolio's list, scrolled to its end: the sections under the last coin. */
    private fun end(): ListView {
        val list = fixture.get("rowsList") as ListView
        var steps = 0
        while (list.lastVisiblePosition < list.count - 1 && steps++ < SCROLL_STEPS) {
            list.scrollListBy(list.height)
            idle()
        }
        return list
    }

    @Test fun underALongPortfolioTheSectionsFollowItsList() {
        @Suppress("UNCHECKED_CAST")
        val buys = fixture.get("purchases") as MutableList<Portfolio.Purchase>
        for ((i, coin) in MORE.withIndex()) buys += Portfolio.Purchase("m$i", coin, 1.0, 10.0, "2026-01-05", 10.0)
        home(opened = false)
        val list = end()
        assertTrue("Under the last coin", texts(list).contains("Проданные монеты"))
        assertNotNull(control(list, "Binance: "))
        assertTrue("«Показать · 1» is a link", tapLink(list, "Показать · 1"))
        idle()
        val coin = control(end(), SOLD)!!
        assertTrue(coin.click())
        idle()
        assertEquals("dogecoin", fixture.get("selectedCoinId"))
    }

    private companion object {
        const val DRAIN_MS = 500L
        const val SCROLL_STEPS = 20
        const val SOLD = "Dogecoin: продана"

        /** Ten more coins: with the fixture's seven, the home page lists them in a ListView. */
        val MORE = listOf(
            "tether", "binancecoin", "ripple", "usd-coin", "cardano",
            "tron", "avalanche-2", "polkadot", "sui", "litecoin",
        )
    }
}
