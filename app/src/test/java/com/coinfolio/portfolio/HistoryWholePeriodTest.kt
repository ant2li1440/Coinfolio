package com.coinfolio.portfolio

import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.HistoryScreen.Page
import com.coinfolio.portfolio.data.AutomaticHistory
import com.coinfolio.portfolio.data.BinanceHistoryClient
import com.coinfolio.portfolio.domain.Portfolio
import java.time.Duration
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * «Всё» on the real «История» page of a portfolio whose past prices are more than one download holds: forty coins
 * bought seven and a half years ago. The page is opened and nothing is pressed. The downloads follow one another
 * until every coin's first day has been asked for, the chart then begins on the day of the first purchase, and the
 * page says the history is loaded, with no «Повторить загрузку» to press.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HistoryWholePeriodTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val screen = HistoryScreen { compose.mainClock.advanceTimeByFrame() }

    @After fun stop() = screen.stop()

    /** Runs what is due, with the clock moved on so the page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun window() = screen.fixture.activity.window.decorView

    private fun shown(): List<String> = UiNodes.texts(window(), whole = true).map { it.value }

    @Test fun allBeginsAtTheFirstPurchaseWithNothingPressed() {
        screen.start("light", false)
        val coins = TICKERS.split(' ').mapNotNull(BinanceHistoryClient::coinOf)
        assertEquals(COINS, coins.size)
        @Suppress("UNCHECKED_CAST")
        val buys = screen.fixture.get("purchases") as MutableList<Portfolio.Purchase>
        buys.clear()
        coins.forEachIndexed { i, coin -> buys += Portfolio.Purchase("w$i", coin, 1.0, PRICE, FIRST_DAY, PRICE) }
        (screen.fixture.get("balanceOperations") as MutableList<*>).clear()

        val earliest = ConcurrentHashMap<String, Long>()
        val pages = AtomicInteger()
        screen.fixture.set(
            "historyGatewayOverride",
            object : AutomaticHistory.Gateway {
                override fun fetch(page: AutomaticHistory.Page): Map<Long, Double> {
                    pages.incrementAndGet()
                    if (!page.hourly) earliest.merge(page.coin, page.from, ::minOf)
                    return (page.from..page.through step page.step).associateWith { PRICE }
                }

                // The test does not wait between requests.
                override fun spacing(source: Int) = 0L
            },
        )
        val empty = emptyMap<String, Map<String, Double>>()
        screen.open(Page.HISTORY, null, mapOf("historicalHorizon" to "all", "dailyHistory" to empty), false, ::settle)

        val first = LocalDate.parse(FIRST_DAY)
        fun begins() = screen.charts().portfolioAllTime()?.firstValued()?.let { LocalDate.ofEpochDay(it.at / DAY_MS) }
        screen.waitFor {
            screen.fixture.get("historyDownload") == null && screen.fixture.get("downloadedHistoryKey") != null &&
                begins() == first
        }
        settle()

        assertEquals(AutomaticHistory.Status.DONE, screen.fixture.get("historyStatus"))
        assertTrue("More pages than one download asks for: ${pages.get()}", pages.get() > ONE_DOWNLOAD)
        val day = first.toEpochDay() * DAY_SECONDS
        assertEquals("Every coin was asked for from its first day", coins.associateWith { day }, earliest.toMap())
        val all = screen.charts().portfolioAllTime()
        assertNotNull(all)
        assertTrue("The first day of «Всё» has a value", all!!.points.first().valued())
        assertEquals(first, LocalDate.ofEpochDay(all.points.first().at / DAY_MS))
        assertTrue("The page says so: ${shown()}", LOADED in shown())
        assertNull("Nothing is left to press", shown().firstOrNull { it == RETRY || it == UNCHECKED })
    }

    private companion object {
        const val SETTLE_STEPS = 20
        const val STEP_MS = 50L

        const val DAY_SECONDS = 86_400L
        const val DAY_MS = 86_400_000L

        const val COINS = 40

        /** Forty coins whose past prices Binance has. */
        const val TICKERS = "BTC ETH SOL BNB XRP DOGE ADA TRX AVAX LINK DOT SUI LTC SHIB UNI NEAR APT XLM ATOM ALGO " +
            "HBAR ETC FIL ICP OP ARB AAVE PEPE SEI INJ BCH POL RENDER GRT THETA XTZ IOTA GALA FLOW 1INCH"
        const val FIRST_DAY = "2019-01-01"
        const val PRICE = 20.0

        /** One download asks for 320 pages at most. */
        const val ONE_DOWNLOAD = 320

        const val LOADED = "История загружена"
        const val RETRY = "Повторить загрузку"
        const val UNCHECKED = "Часть диапазонов ещё не проверена. Загруженные даты сохранены."
    }
}
