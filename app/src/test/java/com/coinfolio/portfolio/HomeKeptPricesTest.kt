package com.coinfolio.portfolio

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.PriceProvider
import com.coinfolio.portfolio.data.QuoteSources
import com.coinfolio.portfolio.ui.quotes.QuotesViewModel
import com.google.firebase.FirebaseApp
import java.io.IOException
import java.time.Duration
import java.time.ZoneId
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
 * The owner's «Нет полной оценки» after pulling the home page down, on the real MainActivity with the fixture's
 * portfolio (bitcoin, ethereum, solana, TON and chainlink, worth 57 146,64 at the prices it starts with).
 *
 * The refresh the user asks for is answered as on the owner's phone: CoinGecko with its limit, and an exchange
 * after it with the prices of bitcoin and ethereum alone. The other three coins keep the prices they had, so the
 * portfolio keeps its value, and a line under the figures says which prices were not updated and from when they
 * are. With no connection at all every price stays and the line says so with the time of the prices.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HomeKeptPricesTest {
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
        OfflineQuotes.install(app)
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun quotes() = fixture.invoke("quotesModel") as QuotesViewModel

    /** The home page as it is drawn now. */
    private fun page(): View {
        idle()
        return fixture.get("pageView") as View
    }

    private fun home(): View {
        fixture.set("selectedSection", "portfolio")
        fixture.set("selectedCoinId", null)
        fixture.invoke("render")
        return page()
    }

    private fun texts(root: View) = UiNodes.texts(root).map { it.value }

    /**
     * The user pulls the page down; [sources] answer from another thread and the answer is taken on the main one.
     * The page is drawn again a moment after it (so the main thread's clock moves on too).
     */
    private fun refresh(sources: QuoteSources) {
        AppContainer.of(app).replaceQuoteSources(sources)
        val model = quotes()
        // The activity reads the prices kept on the device as it starts, on another thread: a refresh waits for it.
        waitWhile { model.cachePending }
        fixture.activity.services.quoteControls().refresh(true)
        // Sources that answer at once may be taken before the call returns: there is nothing to wait for then.
        waitWhile { model.busy }
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        idle()
    }

    private fun waitWhile(busy: () -> Boolean) {
        var waited = 0
        while (busy() && waited++ < WAIT_STEPS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(WAIT_MS))
            compose.mainClock.advanceTimeByFrame()
            Thread.sleep(WAIT_MS)
        }
        assertFalse("Done in time", busy())
    }

    private fun day(at: Long) = Texts.date(app, R.string.date_day_time, at, ZoneId.systemDefault())

    @Test fun aRefreshThatPricesOnlySomeCoinsKeepsTheValueAndSaysWhichPricesAreOld() {
        val before = texts(home())
        assertTrue(before.toString(), before.contains(Formats.money(COINS)))
        assertFalse("Nothing to say of the prices yet", before.any { it.contains("Цены: ") })
        val since = day(quotes().time)

        refresh(Limited)

        val after = texts(page())
        assertEquals(setOf("solana", "the-open-network", "chainlink"), quotes().kept.keys)
        assertFalse(after.toString(), after.contains("Нет полной оценки"))
        // Bitcoin and ethereum at their new prices, the other three at the ones they had.
        val worth = COINS + BITCOINS * (BITCOIN_NOW - BITCOIN_WAS) + ETHERS * (ETHER_NOW - ETHER_WAS)
        assertTrue(after.toString(), after.contains(Formats.money(worth)))
        val note = after.single { it.contains("Не обновились цены") }
        val said = "$LIMIT Не обновились цены: SOL, TON, LINK. Показаны последние известные, от $since. · Цены: "
        assertTrue(note, note.startsWith(said))
        // Every coin is still a row with its value: none is left without one.
        val rows = UiNodes.all(page()).map { it.description }.filter { it.startsWith("Позиция ") }
        assertEquals(rows.toString(), OWN, rows.size)
        assertTrue(rows.toString(), rows.all { it.contains(". Стоимость ") })
    }

    @Test fun withNoConnectionEveryPriceStaysAndThePageSaysFromWhenTheyAre() {
        home()
        val since = day(quotes().time)

        refresh(Offline)

        val after = texts(page())
        assertTrue(after.toString(), after.contains(Formats.money(COINS)))
        assertFalse(after.toString(), after.contains("Нет полной оценки"))
        assertTrue(after.toString(), after.contains("$NO_CONNECTION · Цены: $since"))
        assertEquals(emptyMap<String, Long>(), quotes().kept)
    }

    @Test fun whenThePricesComeAgainTheNoteGoes() {
        home()
        refresh(Limited)
        assertTrue(texts(page()).any { it.contains("Не обновились цены") })

        refresh(Whole)

        val after = texts(page())
        assertFalse(after.toString(), after.any { it.contains("Не обновились цены") || it.contains("Цены: ") })
        assertEquals(emptyMap<String, Long>(), quotes().kept)
        val worth = COINS + BITCOINS * (BITCOIN_NOW - BITCOIN_WAS) + ETHERS * (ETHER_NOW - ETHER_WAS)
        assertTrue(after.toString(), after.contains(Formats.money(worth)))
    }

    /** CoinGecko answers with its limit; an exchange prices bitcoin and ethereum alone. */
    private object Limited : QuoteSources {
        override val providers = listOf(
            PriceProvider { throw IOException(LIMIT) },
            PriceProvider { ids ->
                val listed = mapOf("bitcoin" to BITCOIN_NOW, "ethereum" to ETHER_NOW)
                CoinGeckoClient.MarketSnapshot(listed.filterKeys { it in ids }, emptyMap())
            },
        )
        override fun fiatRates(): Map<String, Double> = throw IOException(LIMIT)
    }

    /** Nothing answers. */
    private object Offline : QuoteSources {
        override val providers = listOf(PriceProvider { throw IOException(NO_CONNECTION) })
        override fun fiatRates(): Map<String, Double> = throw IOException(NO_CONNECTION)
    }

    /** CoinGecko prices every coin of the fixture again. */
    private object Whole : QuoteSources {
        override val providers = listOf(
            PriceProvider { ids ->
                val all = mapOf("bitcoin" to BITCOIN_NOW, "ethereum" to ETHER_NOW, "solana" to 152.0,
                    "the-open-network" to 4.85, "chainlink" to 18.7)
                CoinGeckoClient.MarketSnapshot(all.filterKeys { it in ids }, emptyMap())
            },
        )
        override fun fiatRates(): Map<String, Double> = throw IOException("no rates")
    }

    private companion object {
        const val DRAIN_MS = 500L
        const val WAIT_STEPS = 1000
        const val WAIT_MS = 10L
        const val SETTLE_STEPS = 20
        const val STEP_MS = 50L

        /** The fixture's coins at the prices it starts with, and how many of them it lists. */
        const val COINS = 57_146.64
        const val OWN = 5

        /** What the fixture holds of bitcoin and ethereum, and their prices before and after the refresh. */
        const val BITCOINS = 0.4496
        const val ETHERS = 4.5
        const val BITCOIN_WAS = 68_400.0
        const val ETHER_WAS = 3_140.0
        const val BITCOIN_NOW = 70_000.0
        const val ETHER_NOW = 3_200.0
        const val LIMIT = "CoinGecko ограничил частоту запросов. Повторите позже."
        const val NO_CONNECTION = "Не удалось соединиться с CoinGecko. Проверьте интернет и повторите."
    }
}
