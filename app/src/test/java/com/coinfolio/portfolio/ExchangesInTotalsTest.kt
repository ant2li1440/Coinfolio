package com.coinfolio.portfolio

import android.appwidget.AppWidgetManager
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.domain.Portfolio
import com.google.firebase.FirebaseApp
import java.time.Duration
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * What the portfolio's exchanges hold, outside the home page's list, in the real MainActivity with the fixture's
 * portfolio (coins worth 57 146,64) and its Binance (30 029,40): the widget says the value the home page says, and
 * «Общий капитал» on «Другие активы» counts that value. Counted in another portfolio, the exchange adds to neither.
 * A portfolio with no purchase is worth on the widget what its exchange holds, until the exchange is counted
 * elsewhere; one with no purchase and no exchange leaves the widget as it was.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangesInTotalsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val app = RuntimeEnvironment.getApplication()
    private val widgets get() = shadowOf(AppWidgetManager.getInstance(app))

    @Before fun start() {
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

    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The texts of the page [section] (the home page is «portfolio»), drawn anew with no coin opened. */
    private fun show(section: String): List<String> {
        fixture.set("selectedCoinId", null)
        fixture.set("selectedSection", section)
        fixture.invoke("render")
        settle()
        return UiNodes.texts(fixture.get("pageView") as View).map { it.value }
    }

    private fun placeAWidget() = widgets.createWidget(PortfolioWidget::class.java, R.layout.widget_portfolio)

    /** The text the widget [id] shows now in its view [view]. */
    private fun text(id: Int, view: Int) = widgets.getViewFor(id).findViewById<TextView>(view).text.toString()

    /** Counts the fixture's Binance in the portfolio [book]: null is the main one, which is open. */
    private fun countIn(book: String?) = Exchanges.setBook(app, Exchanges.BINANCE, book)

    /** The portfolio left with no purchase and no operation. */
    private fun noRecords() {
        (fixture.get("purchases") as MutableList<*>).clear()
        (fixture.get("balanceOperations") as MutableList<*>).clear()
    }

    private fun money(value: Double) = Formats.money(value)

    @Test fun theWidgetSaysTheValueTheHomePageSays() {
        val widget = placeAWidget()
        show("portfolio")
        assertEquals("The coins alone: the exchange is another portfolio's", money(COINS),
            text(widget, R.id.widget_value))
        val move = text(widget, R.id.widget_change)
        assertTrue("The coins moved: $move", move.contains("%"))

        countIn(null)
        val home = show("portfolio")

        assertEquals(money(COINS + BINANCE), text(widget, R.id.widget_value))
        assertTrue("As the home page says it: $home", home.contains(money(COINS + BINANCE)))
        assertEquals("The day's move is the records' own", move, text(widget, R.id.widget_change))

        countIn(ELSEWHERE)
        show("portfolio")
        assertEquals("Moved to another portfolio, the exchange leaves the widget", money(COINS),
            text(widget, R.id.widget_value))
    }

    /** The owner's own case: nothing recorded, everything on an exchange. */
    @Test fun aPortfolioWithNoPurchaseIsWorthOnTheWidgetWhatItsExchangeHolds() {
        val widget = placeAWidget()
        noRecords()
        countIn(null)
        val home = show("portfolio")

        assertTrue("The home page: $home", home.contains(money(BINANCE)))
        assertEquals(money(BINANCE), text(widget, R.id.widget_value))
        assertEquals("No recorded coin to move", Texts.get(app, R.string.change_24h_no_data),
            text(widget, R.id.widget_change))

        countIn(ELSEWHERE)
        show("portfolio")
        assertEquals("Counted elsewhere, the exchange leaves the widget", money(0.0), text(widget, R.id.widget_value))
    }

    /** As before exchanges were counted: an empty portfolio saves nothing for the widget. */
    @Test fun aPortfolioWithNoPurchaseAndNoExchangeLeavesTheWidgetAsItWas() {
        val widget = placeAWidget()
        noRecords()
        show("portfolio")

        assertFalse(app.getSharedPreferences("coinfolio_summary_v1", 0).contains("snapshot"))
        assertEquals("Откройте Coinfolio и войдите", text(widget, R.id.widget_change))
    }

    @Test fun theTotalCapitalCountsThePortfolioAsItsHomePageDoes() {
        @Suppress("UNCHECKED_CAST")
        val others = fixture.get("otherAssets") as MutableList<Portfolio.OtherAsset>
        others.clear()
        others += Portfolio.OtherAsset("o", "Сейф", SAFE, "USD")
        fun capital() = show("other").let { it[it.indexOf("ОБЩИЙ КАПИТАЛ") + 1] }

        assertEquals("The exchange is another portfolio's", money(COINS + SAFE), capital())
        countIn(null)
        assertEquals(money(COINS + BINANCE + SAFE), capital())
        assertTrue("The value of the home page", show("portfolio").contains(money(COINS + BINANCE)))
    }

    private companion object {
        const val DRAIN_MS = 500L
        const val SETTLE_STEPS = 4
        const val STEP_MS = 250L

        /** The fixture's coins held now, at its prices, and what its Binance holds and prices. */
        const val COINS = 57_146.64
        const val BINANCE = 30_029.4

        /** A thousand dollars in a safe. */
        const val SAFE = 1_000.0

        /** A portfolio that is not the open one. */
        const val ELSEWHERE = "b1"
    }
}
