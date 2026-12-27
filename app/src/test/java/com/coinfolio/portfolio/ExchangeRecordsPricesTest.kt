package com.coinfolio.portfolio

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.DayPriceSearch
import com.coinfolio.portfolio.data.ExchangeDayPrices
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.HeldRecordsRepository
import com.coinfolio.portfolio.data.PriceProvider
import com.coinfolio.portfolio.data.QuoteSources
import com.coinfolio.portfolio.data.imports.DayPrices
import com.coinfolio.portfolio.ui.UiText
import com.google.firebase.FirebaseApp
import java.io.IOException
import java.time.Duration
import java.util.Collections
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * The prices of the coins that the exchanges' histories add are asked for as those of the coins written down by
 * hand, and one that no source prices is named. Here nothing is recorded by hand, and a Bybit counted in the
 * portfolio holds half a bitcoin and 1 000 USDT that it priced when first seen and prices no more.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangeRecordsPricesTest {
    /** A source that prices bitcoin alone, and remembers what it was asked. */
    private class Asked : QuoteSources {
        val ids: MutableList<Set<String>> = Collections.synchronizedList(ArrayList())
        override val providers = listOf(
            PriceProvider { asked ->
                ids += asked
                CoinGeckoClient.MarketSnapshot(mapOf("bitcoin" to BITCOIN).filterKeys { it in asked }, emptyMap())
            },
        )
        override fun fiatRates(): Map<String, Double> = throw IOException("offline")
    }

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val activity: MainActivity get() = controller.get()
    private val sources = Asked()

    @Before fun start() {
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        AppContainer.of(app).replaceQuoteSources(sources)
        AppContainer.of(app).replaceDayPrices(DayPriceSearch({ _, _ -> throw IOException("offline") }))
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        val nowhere = ExchangeDayPrices.Finder { DayPrices { _, _ -> null } }
        AppContainer.of(app).replaceHeldRecords(HeldRecordsRepository(app, nowhere, Dispatchers.Unconfined))
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
        activity.records.purchases.clear()
        activity.records.balanceOperations.clear()
        activity.records.forgetFigures()
        activity.held.start()
        bybitHolds(System.currentTimeMillis() - DAY, 1.0)
        bybitHolds(System.currentTimeMillis() - MINUTE, null)
        settle()
    }

    @After fun stop() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        for (exchange in Exchanges.ALL) Exchanges.disconnect(app, exchange)
    }

    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
    }

    /** Bybit read at [time]: half a bitcoin it does not price, and 1 000 USDT at [dollar], or without a price. */
    private fun bybitHolds(time: Long, dollar: Double?) {
        app.getSharedPreferences("coinfolio_exchange_keys_v1", Context.MODE_PRIVATE).edit()
            .putString(Exchanges.BYBIT, "fixture").commit()
        if (!Exchanges.hasBook(app, Exchanges.BYBIT)) Exchanges.setBook(app, Exchanges.BYBIT, null)
        val held = listOf(Exchanges.Balance("BTC", 0.5, 60_000.0.takeIf { dollar != null }),
            Exchanges.Balance("USDT", 1_000.0, dollar))
        Exchanges.keep(app, Exchanges.Snapshot(Exchanges.BYBIT, time, held))
    }

    /** A refresh the user asked for, and its answer: the sources answer off the main thread, in real time. */
    private fun refresh() {
        val before = sources.ids.size
        activity.services.quoteControls().refresh(true)
        var waited = 0
        while (sources.ids.size == before || activity.models.quotesModel().busy) {
            assertTrue("The prices were asked and came", waited++ < WAIT_STEPS)
            Thread.sleep(WAIT_MS)
            shadowOf(Looper.getMainLooper()).idle()
        }
        settle()
    }

    @Test fun thePricesOfTheCoinsTheExchangesAddAreAskedFor() {
        assertEquals(setOf("bitcoin", "tether"), activity.records.countedPurchases().map { it.coin }.toSet())

        refresh()

        assertEquals(setOf("bitcoin", "tether"), sources.ids.last())
    }

    @Test fun aCoinOfTheirsThatNothingPricesIsNamed() {
        refresh()

        val problem = activity.models.quotesModel().error
        assertTrue("$problem", problem is UiText.Resource)
        assertEquals(listOf<Any>("USDT"), (problem as UiText.Resource).args)
    }

    private companion object {
        const val DRAIN_MS = 500L
        const val SETTLE_STEPS = 4
        const val STEP_MS = 250L
        const val MINUTE = 60_000L
        const val DAY = 86_400_000L
        const val WAIT_STEPS = 1000
        const val WAIT_MS = 10L
        const val BITCOIN = 70_000.0
    }
}
