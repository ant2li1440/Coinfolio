package com.coinfolio.portfolio

import android.app.Dialog
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.PriceProvider
import com.coinfolio.portfolio.data.PriceSource
import com.coinfolio.portfolio.data.QuoteSources
import com.coinfolio.portfolio.data.QuotesRepository
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.quotes.QuotesViewModel
import java.io.IOException
import java.time.Duration
import java.time.ZoneId
import java.util.function.BooleanSupplier
import java.util.function.LongSupplier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** The quote refresh as the screens use it: what is fetched, the status line, the button and settings. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class QuoteControlsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val dispatcher = StandardTestDispatcher()
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { hidden }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val now = System.currentTimeMillis() // the status line compares with the real clock

    /** Shows the dialogs as the app does: styled, and with what a button drawn by Compose needs to be drawn. */
    private val shower = AccountDialogs(activity, kit, motion) { false }

    /** Prices [from] the sources named and quoted [at] the times given (none by default). */
    private class Fake(var prices: Map<String, Double>) : QuoteSources {
        var calls = 0
        var from: Map<String, PriceSource> = emptyMap()
        var at: Map<String, Long> = emptyMap()

        /** What the main source fails with (a rate limit, no connection); it answers when null. */
        var failure: String? = null

        /** What an exchange asked after the main source prices; nothing by default. */
        var fallback: Map<String, Double> = emptyMap()
        override val providers = listOf(
            PriceProvider { ids ->
                calls++
                failure?.let { throw IOException(it) }
                CoinGeckoClient.MarketSnapshot(prices.filterKeys { it in ids }, emptyMap(), from, at)
            },
            PriceProvider { ids -> CoinGeckoClient.MarketSnapshot(fallback.filterKeys { it in ids }, emptyMap()) },
        )
        override fun fiatRates(): Map<String, Double> = mapOf("EUR" to .92)
    }

    private val sources = Fake(mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0))
    private lateinit var model: QuotesViewModel
    private lateinit var controls: QuoteControls
    private var hidden = false
    private var active = true
    private var ready = true
    private var sameSession = true
    private val fiat = mutableListOf<Map<String, Double>>()
    private val fresh = mutableListOf<Pair<Map<String, Double>, Set<String>>>()
    private val shown = mutableListOf<Boolean>()
    private val saved = mutableListOf<String>()
    private var changes = 0
    private var buys = listOf(
        Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0),
        Portfolio.Purchase("p2", "ethereum", 2.0, 3000.0, "2025-10-01", 6000.0),
    )

    @Before fun setUp() {
        AppLanguage.use(false)
        Dispatchers.setMain(dispatcher)
        activity.getSharedPreferences("MainActivity", Context.MODE_PRIVATE).edit().clear().commit()
        model = QuotesViewModel(QuotesRepository(activity, sources, dispatcher), auto = true, minutes = 5,
            elapsed = LongSupplier { now - 1_769_000_000_000L }, wall = LongSupplier { now })
        controls = QuoteControls(activity, kit, object : QuoteControls.Host {
            override fun model() = model
            override fun active() = active
            override fun ledgerReady() = ready
            override fun amountsHidden() = hidden
            override fun purchases() = buys
            override fun operations() = emptyList<Portfolio.BalanceOperation>()
            override fun session() = BooleanSupplier { sameSession }
            override fun saveFiat(rates: Map<String, Double>) { fiat += rates }
            override fun quotesChanged() { changes++ }
            override fun missingQuotes() = buys.map { it.coin }.filter { it !in model.prices }
            override fun symbols(ids: List<String>) = ids.joinToString(", ") { Portfolio.asset(it).symbol }
            override fun saveFresh(prices: Map<String, Double>, requested: Set<String>, at: Long) {
                fresh += prices to requested
            }
            override fun shown(changed: Boolean) { shown += changed }
            override fun render() {}
            override fun retryHistory() { saved += "history" }
            override fun openHistory() { saved += "open history" }
            override fun saveAuto(on: Boolean) { saved += "auto=$on" }
            override fun saveMinutes(minutes: Int) { saved += "minutes=$minutes" }
            override fun question(): KitDialog.Builder = shower.question()
        })
    }

    @After fun tearDown() {
        shower.dismissAll()
        activity.setContentView(View(activity))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        Dispatchers.resetMain()
    }

    /** Runs [body], then stops the refresh timer: it reschedules itself, so the test would never go idle. */
    private fun quotes(body: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            body()
        } finally {
            model.detach()
        }
    }

    /** The status line and «↻ Обновить цены и историю» as the history panel ends with them. */
    private fun panel() = LinearLayout(activity).also { addRefresh(it) }

    private fun addRefresh(panel: LinearLayout) =
        panel.addView(linesView(activity, controls.refreshLines()), LinearLayout.LayoutParams(-1, -2))

    /** Puts [panel] on the screen and lets Compose draw what changed in it. */
    private fun onScreen(panel: View) {
        if (panel.parent == null) activity.setContentView(panel)
        // Compose shows a change on its next frame: the test's own clock gives that frame (an earlier test of the
        // run can leave Compose's shared one silent under Robolectric), and the change is sent to it first (see
        // PerformanceChartTest.settle).
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
    }

    /** The button described as [description] in [root], as Compose shows it after its next frame (see [onScreen]). */
    private fun button(root: View, description: String): UiNodes.Node? {
        shadowOf(Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        return UiNodes.find(root, description)
    }

    /** The dialog opened last, as Compose shows it after its next frame (see [onScreen]). */
    private fun latestDialog(): Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    /** The panel's status line, on the screen, as it reads there (a View or Compose). */
    private fun status(panel: View): String {
        onScreen(panel)
        return UiNodes.texts(panel).first { it.value != REFRESH }.value
    }

    /** The panel's «↻ Обновить цены и историю», on the screen, as a screen reader finds it (a View or Compose). */
    private fun button(panel: View): UiNodes.Node {
        onScreen(panel)
        return UiNodes.find(panel, REFRESH)!!
    }

    /**
     * A page drawn again keeps where it was scrolled before its first frame, so the status line must already say
     * what it says, as tall as it stays, in that frame (a TextView did; Compose shows a change only from the next).
     */
    @Test fun theStatusIsShownFromTheFirstFrame() = quotes {
        val panel = LinearLayout(activity)
        activity.setContentView(panel)
        shadowOf(Looper.getMainLooper()).idle()
        var first: List<String>? = null
        panel.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                panel.viewTreeObserver.removeOnPreDrawListener(this)
                first = UiNodes.texts(panel).map { it.value }
                return true
            }
        })
        addRefresh(panel)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(first.toString(), first!!.contains("Цены не загружены"))
    }

    @Test fun aManualRefreshShowsProgressThenThePricesAndRecordsThem() = quotes {
        val panel = panel()
        assertEquals("Цены не загружены", status(panel))
        assertTrue(button(panel).click())
        assertEquals("Обновляем цены…", status(panel))
        assertFalse(button(panel).enabled)
        assertEquals(listOf("history"), saved)
        runCurrent()
        assertEquals(mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0), model.prices)
        assertEquals(listOf(mapOf("EUR" to .92)), fiat)
        assertEquals(listOf(model.prices to setOf("bitcoin", "ethereum")), fresh)
        assertEquals(listOf(true), shown)
        assertEquals(1, changes)
        assertTrue(button(panel).enabled)
        assertTrue(status(panel), status(panel).startsWith("Цены: "))
    }

    @Test fun theStatusSaysWhereThePricesCameFrom() = quotes {
        sources.from = mapOf("bitcoin" to PriceSource.OKX, "ethereum" to PriceSource.COINGECKO)
        val panel = panel()
        controls.refresh(true)
        runCurrent()
        assertEquals(sources.from, model.sources)
        // In the order the sources are asked in, after the time of the prices.
        val said = status(panel)
        assertTrue(said, said.matches(Regex("Цены: \\d\\d\\.\\d\\d\u00A0\\d\\d:\\d\\d · CoinGecko, OKX")))
    }

    @Test fun theSamePricesFromAnotherSourceOrQuotedLaterAreDrawnAgain() = quotes {
        controls.refresh(true)
        runCurrent()
        // The same prices, now from OKX: the page is drawn again for the line that says where a price came from.
        sources.from = mapOf("bitcoin" to PriceSource.OKX, "ethereum" to PriceSource.OKX)
        controls.refresh(true)
        runCurrent()
        // The same prices from the same source, now with the time each was quoted.
        sources.at = mapOf("bitcoin" to QUOTED_AT, "ethereum" to QUOTED_AT)
        controls.refresh(true)
        runCurrent()
        // Nothing new at all: nothing to draw again.
        controls.refresh(true)
        runCurrent()
        assertEquals(4, sources.calls)
        assertEquals(listOf(true, true, true, false), shown)
        assertEquals("the analytics are calculated again only for new prices", 1, changes)
    }

    @Test fun aCoinWithoutAQuoteIsNamedUnlessAmountsAreHidden() = quotes {
        sources.prices = mapOf("bitcoin" to 68400.0)
        val panel = panel()
        controls.refresh(true)
        runCurrent()
        val error = model.error!!.said(activity)
        assertTrue(error, error.startsWith("Нет котировок: ETH. "))
        assertTrue("The bitcoin price is still recorded", fresh.single().first.containsKey("bitcoin"))
        assertTrue(status(panel).startsWith("Нет котировок: ETH. "))
        hidden = true
        controls.updateStatus()
        assertTrue(status(panel), status(panel).startsWith("Не удалось обновить цены. · Цены: "))
    }

    /**
     * The owner's «Нет полной оценки» after a pull to refresh: the main source answers with its limit and an
     * exchange prices bitcoin alone. Ethereum keeps the price it had; the line says what went wrong, which price
     * was not updated and from when it is, and nothing is recorded in the history as today's.
     */
    @Test fun aCoinTheRefreshDidNotPriceKeepsItsPriceAndTheLineSaysFromWhen() = quotes {
        val panel = panel()
        controls.refresh(true)
        runCurrent()
        assertNull(controls.problem())
        val since = Texts.date(activity, R.string.date_day_time, model.time, ZoneId.systemDefault())

        sources.failure = "CoinGecko ограничил частоту запросов. Повторите позже."
        sources.fallback = mapOf("bitcoin" to 69000.0)
        controls.refresh(true)
        runCurrent()
        assertEquals(mapOf("bitcoin" to 69000.0, "ethereum" to 3140.0), model.prices)
        assertEquals(setOf("ethereum"), model.kept.keys)
        val said = "CoinGecko ограничил частоту запросов. Повторите позже. Не обновились цены: ETH. " +
            "Показаны последние известные, от $since. · Цены: "
        assertTrue(status(panel), status(panel).startsWith(said))
        assertEquals(status(panel), controls.problem())
        assertEquals("only the refresh that priced every coin is recorded", 1, fresh.size)
        assertEquals(listOf(true, true), shown)
        assertEquals(2, changes)

        // The amounts are hidden: no coin is named, as in every other line about prices.
        hidden = true
        controls.updateStatus()
        assertTrue(status(panel), status(panel).startsWith("Не удалось обновить цены. · Цены: "))
        assertEquals(status(panel), controls.problem())
        hidden = false

        // The main source answers again: the line is the plain one and the page is drawn without the note.
        sources.failure = null
        sources.prices = mapOf("bitcoin" to 69000.0, "ethereum" to 3140.0)
        controls.refresh(true)
        runCurrent()
        assertNull(controls.problem())
        assertTrue(status(panel), status(panel).startsWith("Цены: "))
        assertEquals("the same prices: drawn again only as the note went", listOf(true, true, true), shown)
        assertEquals(2, changes)
        assertEquals(2, fresh.size)
    }

    /** The main source answers without a coin it priced before: no failure, yet the price is not today's. */
    @Test fun aPriceKeptWithoutAFailureIsSaidAndTheDayIsNotRecordedWithIt() = quotes {
        val panel = panel()
        controls.refresh(true)
        runCurrent()
        val since = Texts.date(activity, R.string.date_day_time, model.time, ZoneId.systemDefault())
        sources.prices = mapOf("bitcoin" to 68400.0)
        controls.refresh(true)
        runCurrent()
        assertEquals(mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0), model.prices)
        val said = "Не обновились цены: ETH. Показаны последние известные, от $since. · Цены: "
        assertTrue(status(panel), status(panel).startsWith(said))
        // What was priced now is offered to the history; the error set keeps the portfolio's total out of it.
        assertEquals(mapOf("bitcoin" to 68400.0), fresh.last().first)
        assertNotNull(model.error)
        assertEquals("the prices are the same; the page is drawn again for the note", listOf(true, true), shown)
        assertEquals(1, changes)
    }

    @Test fun manyKeptPricesAreNamedByTheFirstFiveAndCounted() = quotes {
        val coins = listOf("bitcoin", "ethereum", "solana", "ripple", "cardano", "dogecoin", "tether", "tron")
        buys = coins.mapIndexed { i, coin -> Portfolio.Purchase("p$i", coin, 1.0, 1.0, "2025-10-01", 1.0) }
        sources.prices = coins.associateWith { 2.0 }
        val panel = panel()
        controls.refresh(true)
        runCurrent()
        val since = Texts.date(activity, R.string.date_day_time, model.time, ZoneId.systemDefault())
        sources.failure = "Лимит."
        sources.fallback = mapOf("bitcoin" to 3.0)
        controls.refresh(true)
        runCurrent()
        val named = coins.subList(1, 6).joinToString(", ") { Portfolio.asset(it).symbol }
        val said = "Лимит. Не обновились цены: $named и ещё 2. Показаны последние известные, от $since. · Цены: "
        assertTrue(status(panel), status(panel).startsWith(said))
        // Five kept: each is named and none is counted.
        buys = buys.take(6)
        sources.failure = null
        sources.prices = coins.take(6).associateWith { 2.0 }
        controls.refresh(true)
        runCurrent()
        sources.failure = "Лимит."
        controls.refresh(true)
        runCurrent()
        assertEquals(5, model.kept.size)
        assertTrue(status(panel), status(panel).startsWith("Лимит. Не обновились цены: $named. Показаны "))
    }

    /** Prices kept since different refreshes: the line says the oldest, so none is older than it says. */
    @Test fun theNoteSaysFromWhenTheOldestOfTheKeptPricesIs() = quotes {
        buys = buys + Portfolio.Purchase("p3", "solana", 1.0, 100.0, "2025-10-01", 100.0)
        val hour = 60 * 60_000L
        // Two hours ago ethereum was not priced and kept the price of a day before; solana was priced then.
        model.replace(mapOf("bitcoin" to 68000.0, "ethereum" to 3100.0, "solana" to 150.0), emptyMap(),
            now - 2 * hour, kept = mapOf("ethereum" to now - 26 * hour))
        val panel = panel()
        sources.failure = "Лимит."
        sources.fallback = mapOf("bitcoin" to 69000.0)
        controls.refresh(true)
        runCurrent()
        assertEquals(mapOf("ethereum" to now - 26 * hour, "solana" to now - 2 * hour), model.kept)
        val oldest = Texts.date(activity, R.string.date_day_time, now - 26 * hour, ZoneId.systemDefault())
        val said = "Лимит. Не обновились цены: ETH, SOL. Показаны последние известные, от $oldest. · Цены: "
        assertTrue(status(panel), status(panel).startsWith(said))
    }

    /** No connection: every price stays, with what went wrong and the time of the prices, on the home page too. */
    @Test fun aRefreshThatFailsAltogetherSaysSoWithTheTimeOfThePricesKept() = quotes {
        val panel = panel()
        controls.refresh(true)
        runCurrent()
        val since = Texts.date(activity, R.string.date_day_time, model.time, ZoneId.systemDefault())
        sources.failure = "Не удалось соединиться с CoinGecko. Проверьте интернет и повторите."
        controls.refresh(true)
        runCurrent()
        assertEquals(mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0), model.prices)
        val said = "Не удалось соединиться с CoinGecko. Проверьте интернет и повторите. · Цены: $since"
        assertEquals(said, controls.problem())
        assertEquals(said, status(panel))
        assertEquals("the prices are the same; the page is drawn again for the note", listOf(true, true), shown)
        // The same failure again: nothing new to draw.
        controls.refresh(true)
        runCurrent()
        assertEquals(listOf(true, true, false), shown)
        assertEquals(1, fresh.size)
        assertEquals(1, changes)
    }

    @Test fun nothingIsFetchedInTheBackgroundOrBeforeTheLedgerLoads() = quotes {
        active = false
        controls.refresh(true)
        ready = false
        active = true
        controls.load()
        runCurrent()
        assertEquals(0, sources.calls)
    }

    @Test fun anAnswerForAnotherAccountKeepsOnlyTheFiatRates() = quotes {
        controls.refresh(true)
        sameSession = false
        runCurrent()
        assertEquals(1, fiat.size)
        assertTrue(model.prices.isEmpty())
        assertTrue(fresh.isEmpty())
        assertNull(model.error)
    }

    @Test fun turningTheAutomaticRefreshOffIsSavedAndDisablesTheInterval() {
        controls.showSettings()
        val dialog = latestDialog()
        val root = dialog.window!!.decorView
        val auto = UiToggles.all(root).single()
        assertEquals(UiToggles.Kind.SWITCH, auto.kind)
        assertEquals("Автоматическое обновление", auto.label)
        assertTrue(auto.on)
        assertTrue("The interval can be chosen", button(root, EVERY_5)!!.enabled)
        assertTrue(auto.click())
        assertFalse(model.auto)
        // The switch shows its new state from the next frame.
        assertFalse(UiToggles.all(latestDialog().window!!.decorView).single().on)
        assertFalse("Not while prices are refreshed by hand", button(root, EVERY_5)!!.enabled)
        assertEquals(listOf("auto=false"), saved)
    }

    /** The interval chosen from the list «Каждые 5 мин» opens is saved, and the button then says it. */
    @Test fun theIntervalChosenIsSavedAndSaidByItsButton() = quotes {
        controls.showSettings()
        val dialog = latestDialog()
        val root = dialog.window!!.decorView
        assertTrue("«$EVERY_5» handled the tap", button(root, EVERY_5)!!.click())
        val choices = latestDialog()
        assertEquals("Интервал обновления", UiDialogs.title(choices))
        assertEquals(listOf("5 минут", "15 минут", "30 минут", "60 минут"), UiDialogs.items(choices))
        assertTrue(UiDialogs.choose(choices, 1)) // «15 минут»
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(15, model.minutes)
        assertEquals(listOf("minutes=15"), saved)
        assertNull(button(root, EVERY_5))
        assertTrue("The button says the interval chosen", button(root, "Каждые 15 мин")!!.enabled)
    }

    @Test fun theIntervalListIsOfferedInEnglishWithNothingButItsRows() = quotes {
        AppLanguage.use(true)
        try {
            controls.showSettings()
            val root = latestDialog().window!!.decorView
            assertTrue(button(root, "Every 5 min")!!.click())
            val choices = latestDialog()

            assertEquals("drawn by Compose", "KitDialog", choices.javaClass.simpleName)
            assertEquals("Refresh interval", UiDialogs.title(choices))
            assertEquals(listOf("5 minutes", "15 minutes", "30 minutes", "60 minutes"), UiDialogs.items(choices))
            assertFalse("No button under the rows", UiDialogs.negative(choices).shown)
            assertFalse(UiDialogs.positive(choices).shown)
        } finally {
            AppLanguage.use(false)
        }
    }

    /** «Данные и источники»: its title, what it shows, «История цен» and «Закрыть», and no third button. */
    @Test fun theSourcesOfferThePriceHistoryAndClose() {
        controls.showSettings()
        val dialog = latestDialog()

        assertEquals("Данные и источники", UiDialogs.title(dialog))
        assertEquals("История цен", UiDialogs.positive(dialog).text)
        assertEquals("Закрыть", UiDialogs.negative(dialog).text)
        assertFalse("No third button", UiDialogs.neutral(dialog).shown)
        val texts = UiNodes.texts(dialog.window!!.decorView).map { it.value }
        val credit = "Цены и история: данные предоставлены CoinGecko (coingecko.com), а также Binance, Coinbase и OKX."
        assertTrue("CoinGecko asks to be named where its data is used: $texts", credit in texts)
        assertTrue(texts.toString(), "Автоматическое обновление" in texts)
    }

    /** «История цен» closes the dialog and opens the history; «Закрыть» only closes it. */
    @Test fun thePriceHistoryIsOpenedAndCloseChangesNothing() {
        controls.showSettings()
        val sources = latestDialog()
        assertTrue(UiDialogs.positive(sources).press())
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(sources.isShowing)
        assertEquals(listOf("open history"), saved)

        saved.clear()
        controls.showSettings()
        val again = latestDialog()
        assertTrue(UiDialogs.negative(again).press())
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(again.isShowing)
        assertEquals(emptyList<String>(), saved)
    }

    @Test fun theSourcesAreDrawnByCompose() {
        controls.showSettings()

        assertEquals("KitDialog", latestDialog().javaClass.simpleName)
    }

    @Test fun theSourcesAreSaidInEnglish() {
        AppLanguage.use(true)
        try {
            controls.showSettings()
            val dialog = latestDialog()

            assertEquals("Data and sources", UiDialogs.title(dialog))
            assertEquals("Price history", UiDialogs.positive(dialog).text)
            assertEquals("Close", UiDialogs.negative(dialog).text)
            val texts = UiNodes.texts(dialog.window!!.decorView).map { it.value }
            assertTrue(texts.toString(), "Automatic refresh" in texts)
        } finally {
            AppLanguage.use(false)
        }
    }

    private companion object {
        const val REFRESH = "↻ Обновить цены и историю"
        const val EVERY_5 = "Каждые 5 мин"

        /** 12 December 2026, 10:15:30 UTC. */
        const val QUOTED_AT = 1_797_070_530_123L
    }
}
