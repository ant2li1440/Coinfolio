package com.coinfolio.portfolio

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestWorkerBuilder
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.PriceProvider
import com.coinfolio.portfolio.data.QuoteSources
import com.coinfolio.portfolio.data.alerts.AlertBook
import com.coinfolio.portfolio.data.alerts.AlertKind
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The alerts set on this phone are checked by WorkManager every 15 minutes while any is set: at the app's own price
 * sources, in the alert's currency at the rates the app last had, the drawdown on the portfolio last shown in the
 * app; an alert that goes off notifies once and then keeps quiet for a day. No network here: the sources are fakes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PriceAlertWorkTest {
    private val app = RuntimeEnvironment.getApplication()
    private val book get() = AppContainer.of(app).alerts
    private val work get() = WorkManager.getInstance(app)
    private val shown get() = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val rates = Formats.rates

    /** Sources that each record the coins they were asked for. */
    private class Sources(vararg val asked: Recording) : QuoteSources {
        override val providers: List<PriceProvider> = asked.toList()
        override fun fiatRates(): Map<String, Double> = throw IOException("no rates")
    }

    /** Prices those of [prices] it is asked for, with [moves]; throws [failure] instead when one is given. */
    private class Recording(
        val prices: Map<String, Double>,
        val moves: Map<String, Double> = emptyMap(),
        val failure: String? = null,
    ) : PriceProvider {
        val asked = mutableListOf<Set<String>>()
        override fun quotes(ids: Set<String>): CoinGeckoClient.MarketSnapshot {
            asked += ids
            failure?.let { throw IOException(it) }
            return CoinGeckoClient.MarketSnapshot(prices.filterKeys { it in ids }, emptyMap(), emptyMap(),
                emptyMap(), moves)
        }
    }

    /**
     * The app last showed half a bitcoin at 60 000 and two ether at 3 000 (36 000 dollars) with a euro at 0,8 dollar's
     * worth of euros per dollar; the app itself is not running, so it has no rates now. Nothing is scheduled yet.
     */
    @Before fun start() {
        AppLanguage.use(false)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        work.cancelUniqueWork(PriceAlertWork.WORK).result.get()
        work.pruneWork().result.get()
        Formats.rates = mapOf("EUR" to 0.8)
        val coins = listOf(
            DailySummary.Coin("bitcoin", "BTC", 0.5, 25000.0, 0.0, 60000.0),
            DailySummary.Coin("ethereum", "ETH", 2.0, 5000.0, 0.0, 3000.0),
        )
        DailySummary.save(app, "uid-1", coins, emptyMap(), false, 1_000L)
        Formats.rates = emptyMap()
    }

    @After fun restore() {
        Formats.rates = rates
        OfflineQuotes.install(app)
    }

    private fun set(kind: AlertKind, coin: String?, threshold: Double, currency: String = "USD", symbol: String = "") =
        (book.add(AlertBook.Draft(kind, coin, threshold, currency, symbol), NOW, VALUE) as AlertBook.Add.Added).alert

    private fun check(sources: Sources, now: Long, mayRetry: Boolean = true): Boolean {
        AppContainer.of(app).replaceQuoteSources(sources)
        return PriceAlertWork.check(app, mayRetry, now)
    }

    private fun prices(vararg prices: Pair<String, Double>) = Sources(Recording(mapOf(*prices)))

    private fun scheduled(): List<WorkInfo> =
        work.getWorkInfosForUniqueWork(PriceAlertWork.WORK).get().filter { !it.state.isFinished }

    private fun notification(id: String): Notification? =
        shown.getNotification("alert-$id", PriceAlertWork.NOTIFICATION_ID)

    private fun title(n: Notification?) = n?.extras?.getCharSequence(Notification.EXTRA_TITLE).toString()

    private fun text(n: Notification?) = n?.extras?.getCharSequence(Notification.EXTRA_TEXT).toString()

    @Test fun checksAreScheduledEveryQuarterOfAnHourOnlyWhileAnAlertIsSet() {
        PriceAlertWork.schedule(app)
        assertEquals(emptyList<WorkInfo>(), scheduled())

        set(AlertKind.PRICE_ABOVE, "bitcoin", 65_000.0)
        PriceAlertWork.schedule(app)
        val checks = scheduled().single()
        assertEquals(TimeUnit.MINUTES.toMillis(15), checks.periodicityInfo?.repeatIntervalMillis)
        assertEquals(NetworkType.CONNECTED, checks.constraints.requiredNetworkType)

        // Another alert keeps the checks that are scheduled.
        set(AlertKind.PRICE_BELOW, "bitcoin", 50_000.0)
        PriceAlertWork.schedule(app)
        assertEquals(checks.id, scheduled().single().id)

        book.remove("1")
        book.remove("2")
        PriceAlertWork.schedule(app)
        assertEquals(emptyList<WorkInfo>(), scheduled())
    }

    @Test fun aPriceThatReachesItsLevelNotifiesOnceADay() {
        set(AlertKind.PRICE_ABOVE, "bitcoin", 65_000.0, symbol = "BTC")
        val below = Recording(mapOf("bitcoin" to 64_000.0))

        assertTrue(check(Sources(below), NOW))
        assertEquals(listOf(setOf("bitcoin")), below.asked)
        assertEquals(0, shown.size())

        assertTrue(check(prices("bitcoin" to 70_000.0), NOW + MINUTE))
        val n = notification("1")
        assertEquals(Texts.get(app, R.string.alert_price_above, "BTC", Formats.unitPriceIn(65_000.0, "USD")), title(n))
        assertEquals(Texts.get(app, R.string.alert_price_now, Formats.unitPriceIn(70_000.0, "USD")), text(n))
        // On the lock screen only that an alert went off.
        assertEquals(NotificationCompat.VISIBILITY_PRIVATE, n?.visibility)
        assertEquals(Texts.get(app, R.string.alert_went_off), text(n?.publicVersion))
        assertEquals(PriceAlertWork.CHANNEL, n?.channelId)
        val channels = app.getSystemService(NotificationManager::class.java)
        val channel = channels.getNotificationChannel(PriceAlertWork.CHANNEL)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        // Opened, it also says when the same alert can notify again.
        val quiet = Texts.get(app, R.string.alert_quiet_day)
        assertEquals("${text(n)}\n$quiet", n?.extras?.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())

        app.getSystemService(NotificationManager::class.java).cancelAll()
        assertTrue(check(prices("bitcoin" to 71_000.0), NOW + MINUTE + DAY - 1))
        assertEquals(0, shown.size())
        assertTrue(check(prices("bitcoin" to 71_000.0), NOW + MINUTE + DAY))
        val again = text(notification("1"))
        assertEquals(Texts.get(app, R.string.alert_price_now, Formats.unitPriceIn(71_000.0, "USD")), again)
        assertEquals(NOW + MINUTE + DAY, book.alerts().single().firedAt)
    }

    @Test fun aPriceInAnotherCurrencyIsCountedAtTheRatesTheAppLastHad() {
        set(AlertKind.PRICE_BELOW, "bitcoin", 60_000.0, "EUR", "BTC")
        set(AlertKind.PRICE_BELOW, "bitcoin", 1_000_000.0, "GBP", "BTC")

        // 70 000 dollars are 56 000 euros; there is no rate for pounds, so that alert cannot be checked.
        assertTrue(check(prices("bitcoin" to 70_000.0), NOW))

        val n = notification("1")
        assertEquals(Texts.get(app, R.string.alert_price_below, "BTC", Formats.unitPriceIn(60_000.0, "EUR")), title(n))
        assertEquals(Texts.get(app, R.string.alert_price_now, Formats.unitPriceIn(56_000.0, "EUR")), text(n))
        assertNull(notification("2"))
        assertNull(book.alerts()[1].firedAt)
    }

    @Test fun aMoveOfTheDayCountsUpOrDownAndAnAlertWithoutATickerShowsTheCoinId() {
        set(AlertKind.DAY_MOVE, "ethereum", 10.0)
        set(AlertKind.DAY_MOVE, "bitcoin", 10.0, symbol = "BTC")
        val moves = Recording(mapOf("ethereum" to 2_400.0, "bitcoin" to 63_000.0),
            mapOf("ethereum" to -12.0, "bitcoin" to 5.0))

        assertTrue(check(Sources(moves), NOW))

        val n = notification("1")
        assertEquals(Texts.get(app, R.string.alert_day_move, "ethereum", Formats.signedPercent(-12.0)), title(n))
        assertEquals(Texts.get(app, R.string.alert_day_move_set, Formats.percent(10.0)), text(n))
        assertNull(notification("2"))
    }

    @Test fun aDrawdownIsCountedOnThePortfolioLastShownFromItsPeakSinceTheAlertWasSet() {
        set(AlertKind.DRAWDOWN, null, 10.0)
        val higher = Recording(mapOf("bitcoin" to 70_000.0, "ethereum" to 3_000.0))

        // 41 000 dollars: a new peak, nothing goes off.
        assertTrue(check(Sources(higher), NOW))
        assertEquals(listOf(setOf("bitcoin", "ethereum")), higher.asked)
        assertEquals(41_000.0, book.alerts().single().peak)
        assertEquals(0, shown.size())

        // Back to the 36 000 the alert was set at: 12 % below the peak.
        assertTrue(check(prices("bitcoin" to 60_000.0, "ethereum" to 3_000.0), NOW + MINUTE))

        val n = notification("1")
        assertEquals(Texts.get(app, R.string.alert_drawdown, Formats.percent(5_000.0 * 100 / 41_000.0)), title(n))
        assertEquals(Texts.get(app, R.string.alert_drawdown_set, Formats.percent(10.0)), text(n))
    }

    @Test fun withoutThePermissionToNotifyNothingIsCheckedOrUsedUp() {
        set(AlertKind.PRICE_ABOVE, "bitcoin", 65_000.0)
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val market = Recording(mapOf("bitcoin" to 70_000.0))

        assertTrue(check(Sources(market), NOW))
        assertEquals(emptyList<Set<String>>(), market.asked)
        assertNull(book.alerts().single().firedAt)

        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(check(Sources(market), NOW + MINUTE))
        assertEquals(NOW + MINUTE, book.alerts().single().firedAt)
        assertEquals(1, shown.size())
    }

    /**
     * Ether falls to 2 400 and is then sold: the app shows half a bitcoin only (and a coin sold out long ago). The
     * fall of ether so far stays in the peak, the sale itself is no fall; a fall of bitcoin after it is.
     */
    @Test fun aSaleIsNotTakenForAFallOfThePortfolio() {
        set(AlertKind.DRAWDOWN, null, 10.0)
        assertTrue(check(prices("bitcoin" to 60_000.0, "ethereum" to 3_000.0), NOW))
        assertEquals(mapOf("bitcoin" to 0.5, "ethereum" to 2.0), book.alerts().single().held)
        val coins = listOf(
            DailySummary.Coin("bitcoin", "BTC", 0.5, 25000.0, 0.0, 60000.0),
            DailySummary.Coin("ripple", "XRP", 0.0, 0.0, 50.0, null),
        )
        DailySummary.save(app, "uid-1", coins, emptyMap(), false, 2_000L)

        val sold = Recording(mapOf("bitcoin" to 60_000.0, "ethereum" to 2_400.0, "ripple" to 0.5))
        assertTrue(check(Sources(sold), NOW + MINUTE))

        // Ether is still asked for: it was held at the peak.
        assertEquals(listOf(setOf("bitcoin", "ripple", "ethereum")), sold.asked)
        assertEquals(0, shown.size())
        val alert = book.alerts().single()
        assertEquals(36_000.0 * 30_000.0 / 34_800.0, alert.peak)
        assertEquals(mapOf("bitcoin" to 0.5), alert.held)

        assertTrue(check(prices("bitcoin" to 54_000.0, "ripple" to 0.5), NOW + 2 * MINUTE))
        val fall = (36_000.0 * 30_000.0 / 34_800.0 - 27_000.0) * 100 / (36_000.0 * 30_000.0 / 34_800.0)
        assertEquals(Texts.get(app, R.string.alert_drawdown, Formats.percent(fall)), title(notification("1")))
    }

    /** Coins held at an earlier peak are valued at fresh prices, or else at the last ones shown, or not at all. */
    @Test fun coinsHeldAreValuedAtFreshPricesOrTheLastShown() {
        val held = requireNotNull(DailySummary.held(app))
        val fresh = mapOf("bitcoin" to doubleArrayOf(70_000.0, 0.0))

        assertEquals(mapOf("bitcoin" to 0.5, "ethereum" to 2.0), held.quantities)
        assertEquals(70_000.0 + 3_000.0, held.valueOf(mapOf("bitcoin" to 1.0, "ethereum" to 1.0), fresh))
        assertNull(held.valueOf(mapOf("bitcoin" to 1.0, "solana" to 1.0), fresh))
    }

    /** No alert, or only a drawdown before the app has shown a portfolio: no price is asked for. */
    @Test fun nothingToCheckAsksForNoPrices() {
        val market = Recording(mapOf("bitcoin" to 70_000.0))
        assertTrue(check(Sources(market), NOW))

        DailySummary.clear(app)
        set(AlertKind.DRAWDOWN, null, 10.0)
        assertTrue(check(Sources(market), NOW))

        assertEquals(emptyList<Set<String>>(), market.asked)
    }

    /** The main source down: a coin no other source prices is tried again later, twice; one priced goes off. */
    @Test fun aCoinLeftWithoutAPriceIsTriedAgainLaterAndAnotherSourcesPriceIsTaken() {
        set(AlertKind.PRICE_ABOVE, "bitcoin", 65_000.0)
        val down = Recording(emptyMap(), failure = "down")
        AppContainer.of(app).replaceQuoteSources(Sources(down, Recording(emptyMap())))

        assertEquals(ListenableWorker.Result.retry(), runWorker(attempt = 1))
        assertEquals(ListenableWorker.Result.success(), runWorker(attempt = 2))
        assertNull(book.alerts().single().firedAt)
        assertEquals(0, shown.size())

        AppContainer.of(app).replaceQuoteSources(Sources(down, Recording(mapOf("bitcoin" to 70_000.0))))
        assertEquals(ListenableWorker.Result.success(), runWorker(attempt = 1))
        assertEquals(1, shown.size())
    }

    private fun runWorker(attempt: Int): ListenableWorker.Result =
        TestWorkerBuilder.from(app, PriceAlertWork.AlertWorker::class.java, Executor { it.run() })
            .setRunAttemptCount(attempt).build().doWork()

    private companion object {
        const val NOW = 1_765_641_600_000L
        const val MINUTE = 60_000L
        const val DAY = 24 * 60 * MINUTE
        const val VALUE = 36_000.0
    }
}
