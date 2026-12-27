package com.coinfolio.portfolio

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.analytics.AnalyticsTabs
import com.coinfolio.portfolio.ui.analytics.AnalyticsViewModel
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
 * «Где лежит» of «Аналитика» in the real MainActivity with the fixture's portfolio and its connected Binance
 * ($30 029.40 of coins it prices, and a token it does not). Counted in the open portfolio, the exchange is a place of
 * it beside the records, and the two come to the value the home page shows. Counted in another portfolio it is no
 * place of this one, and the page says nothing of places. The amounts hidden, nothing of them is shown.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AnalyticsPlacesTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val app: Application get() = RuntimeEnvironment.getApplication()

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
        AppLanguage.use(false)
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * The texts of the page [section], drawn anew, with the amounts [hidden] or shown; «Аналитика» is open on the
     * tab the places are on.
     */
    private fun texts(section: String, hidden: Boolean = false): List<String> {
        ViewModelProvider(fixture.activity)[AnalyticsViewModel::class.java].tab = AnalyticsTabs.COMPOSITION
        fixture.set("balancesHidden", hidden)
        fixture.set("selectedSection", section)
        fixture.set("selectedCoinId", null)
        fixture.invoke("render")
        idle()
        return UiNodes.texts(fixture.get("pageView") as View).map { it.value }
    }

    /** Counts the fixture's Binance in the portfolio [book]: null is the main one, which is open. */
    private fun countIn(book: String?) = Exchanges.setBook(app, Exchanges.BINANCE, book)

    /** What the open portfolio's records are worth now. */
    private fun recorded() = (fixture.invoke("shownSnapshot") as PortfolioAnalytics.Snapshot).totalValue!!

    @Test fun anExchangeCountedInThePortfolioIsAPlaceOfItBesideTheRecords() {
        countIn(null)
        val texts = texts("analytics")
        val recorded = recorded()
        val whole = recorded + BINANCE
        assertTrue("The records are the larger place here", recorded > BINANCE)
        val from = texts.indexOf("Где лежит")
        assertTrue("«Где лежит» is on the page: $texts", from >= 0)
        assertEquals(
            listOf(
                "Ручные записи", Formats.money(recorded), Formats.percent(HUNDRED * recorded / whole),
                "Binance", Formats.money(BINANCE), Formats.percent(HUNDRED * BINANCE / whole),
                "Стоимость портфеля", Formats.money(whole),
            ),
            texts.subList(from + 2, from + 10),
        )
    }

    /** Old sums, new figures: what the places come to is the value the home page shows, exchange and all. */
    @Test fun thePlacesComeToTheValueTheHomePageShows() {
        countIn(null)
        val analytics = texts("analytics")
        val total = analytics[analytics.indexOf("Где лежит") + 9]
        assertEquals(Formats.money(recorded() + BINANCE), total)
        val home = texts("portfolio")
        assertTrue("The home page's value is $total: $home", total in home)
    }

    @Test fun anExchangeCountedInAnotherPortfolioIsNoPlaceOfThisOne() {
        val texts = texts("analytics")
        assertFalse("Где лежит" in texts)
        assertTrue("The rest of the page is there", "Распределение" in texts)
    }

    @Test fun withTheAmountsHiddenNothingOfThePlacesIsShown() {
        countIn(null)
        val texts = texts("analytics", hidden = true)
        assertFalse("Где лежит" in texts)
        assertFalse(texts.toString(), texts.any { it == Formats.money(BINANCE) })
    }

    /** «Глаз» set to leave the percents: each place keeps its share, and its value is hidden, as the whole is. */
    @Test fun withThePercentsLeftThePlacesKeepTheirShares() {
        countIn(null)
        AppContainer.of(fixture.activity).settings.setEyeKeepsPercents(true)
        val texts = texts("analytics", hidden = true)
        val whole = recorded() + BINANCE
        val from = texts.indexOf("Где лежит")
        assertEquals(
            listOf(
                "Ручные записи", "••••", Formats.percent(HUNDRED * recorded() / whole),
                "Binance", "••••", Formats.percent(HUNDRED * BINANCE / whole),
                "Стоимость портфеля", "••••",
            ),
            texts.subList(from + 2, from + 10),
        )
    }

    private companion object {
        const val DRAIN_MS = 500L
        const val HUNDRED = 100.0

        /** What the fixture's Binance holds and prices: 0.31 BTC, 45 SOL, 1 250.4 USDT and 1.2 BNB. */
        const val BINANCE = 30_029.4
    }
}
