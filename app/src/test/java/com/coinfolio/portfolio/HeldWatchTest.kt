package com.coinfolio.portfolio

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.ExchangeDayPrices
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.FxHistory
import com.coinfolio.portfolio.data.HeldRecords
import com.coinfolio.portfolio.data.HeldRecordsRepository
import com.coinfolio.portfolio.data.imports.DayPrices
import com.coinfolio.portfolio.domain.Portfolio
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseUser
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.LocalDate
import java.util.Collections
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * The page of a ledger that just came waits a moment for what its exchanges add, so that it is not drawn without it
 * and again with it; with no exchange counted in the portfolio it waits for nothing. Here the working-out runs only
 * when the test lets it ([work]).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HeldWatchTest {
    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val activity: MainActivity get() = controller.get()
    private val waiting = ArrayList<Runnable>()

    @Before fun start() {
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        val later = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                waiting += block
            }
        }
        val nowhere = ExchangeDayPrices.Finder { DayPrices { _, _ -> null } }
        AppContainer.of(app).replaceHeldRecords(HeldRecordsRepository(app, nowhere, later))
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
    }

    @After fun stop() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        for (exchange in Exchanges.ALL) Exchanges.disconnect(app, exchange)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** Which page is on screen now: every redraw begins a new page in the frame, counted by it. */
    private fun drawn(): Int = fixture.get("screens") as Int

    /** What was asked to be worked out off the main thread is, and its answer comes. */
    private fun work() {
        while (waiting.isNotEmpty()) {
            waiting.removeAt(0).run()
            idle()
        }
    }

    /** Bybit read a minute ago: fresh, so the page does not read it again (the fixture's key reads nothing). */
    private fun bybitIsCounted() {
        app.getSharedPreferences("coinfolio_exchange_keys_v1", Context.MODE_PRIVATE).edit()
            .putString(Exchanges.BYBIT, "fixture").commit()
        Exchanges.setBook(app, Exchanges.BYBIT, null)
        val balances = listOf(Exchanges.Balance("BTC", 0.5, 60_000.0))
        Exchanges.keep(app, Exchanges.Snapshot(Exchanges.BYBIT, System.currentTimeMillis() - MINUTE, balances))
    }

    @Test fun theRedrawOfALedgerThatCameWaitsForWhatItsExchangesAdd() {
        bybitIsCounted()
        activity.held.start()
        idle()
        work()
        assertFalse("Worked out for the ledger the fixture loaded", activity.records.held().same(HeldRecords.NONE))
        assertEquals("Nothing is on its way", QUICK, activity.held.redrawDelay())

        // The user keeps another coin now: the exchanges' tickers may mean other coins.
        val coin = Portfolio.Asset("mine", "MINE", "A coin of mine", "M")
        activity.records.customAssets[coin.id] = coin
        activity.held.ledgerChanged()

        assertEquals(HeldWatch.WAIT_MS, activity.held.redrawDelay())
        idle()
        work()
        assertEquals("It came", QUICK, activity.held.redrawDelay())
    }

    @Test fun aLedgerThatCameAsItWasWaitsForNothing() {
        bybitIsCounted()
        activity.held.start()
        idle()
        work()

        activity.held.ledgerChanged()

        assertEquals(QUICK, activity.held.redrawDelay())
        assertTrue("Nothing was asked to be worked out again", waiting.isEmpty())
    }

    @Test fun withNoExchangeCountedInThePortfolioNothingIsWaitedFor() {
        activity.held.start()
        idle()
        val coin = Portfolio.Asset("mine", "MINE", "A coin of mine", "M")
        activity.records.customAssets[coin.id] = coin

        activity.held.ledgerChanged()

        assertEquals(QUICK, activity.held.redrawDelay())
        assertTrue("And no thread is asked", waiting.isEmpty())
        assertSame(HeldRecords.NONE, activity.records.held())
    }

    @Test fun signingOutWaitsForNothingAndFollowsNothing() {
        bybitIsCounted()
        activity.held.start()
        idle()
        work()
        val coin = Portfolio.Asset("mine", "MINE", "A coin of mine", "M")
        activity.records.customAssets[coin.id] = coin
        activity.held.ledgerChanged()
        assertEquals(HeldWatch.WAIT_MS, activity.held.redrawDelay())

        activity.switcher.switchAccount(null as FirebaseUser?)

        assertEquals(QUICK, activity.held.redrawDelay())
        activity.held.ledgerChanged()
        assertEquals("No session follows its exchanges", QUICK, activity.held.redrawDelay())
    }

    /** A coin kept under another ticker may be another exchange's asset: that alone is a change. */
    @Test fun aCoinKeptUnderAnotherTickerIsAChange() {
        bybitIsCounted()
        activity.records.customAssets["mine"] = Portfolio.Asset("mine", "MINE", "A coin of mine", "M")
        activity.held.start()
        idle()
        work()

        activity.records.customAssets["mine"] = Portfolio.Asset("mine", "BTC", "A coin of mine", "M")
        activity.held.ledgerChanged()

        assertEquals(HeldWatch.WAIT_MS, activity.held.redrawDelay())
    }

    /** A watch that stopped is told nothing more, whatever ledger its screen still shows. */
    @Test fun aWatchThatStoppedWaitsForNothing() {
        bybitIsCounted()
        activity.held.start()
        idle()
        work()
        activity.held.stop()
        activity.records.customAssets["mine"] = Portfolio.Asset("mine", "MINE", "A coin of mine", "M")

        activity.held.ledgerChanged()

        assertEquals(QUICK, activity.held.redrawDelay())
    }

    /** A screen whose session was never followed (signed out) waits for nothing that will not come. */
    @Test fun withNoSessionFollowedNothingIsWaitedFor() {
        activity.held.ledgerChanged()

        assertEquals(QUICK, activity.held.redrawDelay())
        assertTrue(waiting.isEmpty())
    }

    /** The page is not drawn without what the exchanges add and again with it: the redraw waits, then comes once. */
    @Test fun thePageOfALedgerThatCameIsDrawnOnceWithWhatTheExchangesAdd() {
        bybitIsCounted()
        activity.held.start()
        idle()
        work()
        pass(SETTLED)
        val coin = Portfolio.Asset("mine", "MINE", "A coin of mine", "M")
        activity.records.customAssets[coin.id] = coin
        val before = drawn()

        activity.events.onLedgerSnapshot(false, true)
        pass(HeldWatch.WAIT_MS - 1)
        assertEquals("Not drawn while what the exchanges add is on its way", before, drawn())

        work()
        pass(SETTLED)
        assertEquals("Drawn once it came", before + 1, drawn())
    }

    /** What the exchanges add may begin before any record: the rates of past days are asked for from its day. */
    @Test fun whatCameAsksForTheRatesOfItsDays() {
        val before = Formats.currency
        val asked = Collections.synchronizedList(ArrayList<LocalDate>())
        val source = FxHistory.Source { _, from, _ ->
            asked += from
            throw IOException("offline")
        }
        AppContainer.of(app).replaceFxHistory(FxHistory(File(app.cacheDir, "fx-held"), source))
        try {
            Formats.currency = "EUR"
            activity.records.purchases.clear()
            activity.records.balanceOperations.clear()
            activity.records.forgetFigures()
            bybitIsCounted()
            activity.held.start()
            idle()

            work()

            var waited = 0
            while (asked.isEmpty() && waited++ < WAIT_STEPS) Thread.sleep(WAIT_MS)
            assertEquals("From the day Bybit was first seen", listOf(LocalDate.now()), asked.toList().distinct())
        } finally {
            Formats.currency = before
        }
    }

    /** What the exchanges add changes the history: the charts are worked out again. */
    @Test fun whatCameMakesTheChartsStale() {
        bybitIsCounted()
        activity.held.start()
        idle()
        activity.screen.historicalInputsDirty = false

        work()

        assertTrue(activity.screen.historicalInputsDirty)
    }

    private companion object {
        const val DRAIN_MS = 500L
        const val MINUTE = 60_000L
        const val WAIT_STEPS = 300
        const val WAIT_MS = 10L

        /** Long after any redraw asked for. */
        const val SETTLED = 1_000L

        /** A redraw for a changed ledger waits this long as ever (LedgerEvents). */
        const val QUICK = 16L
    }
}
