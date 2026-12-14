package com.coinfolio.portfolio

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.coinfolio.portfolio.data.BackgroundPrices
import com.coinfolio.portfolio.data.alerts.AlertCheck
import com.coinfolio.portfolio.data.alerts.AlertKind
import com.coinfolio.portfolio.data.alerts.AlertMarket
import com.coinfolio.portfolio.data.alerts.PriceAlert
import java.util.concurrent.TimeUnit

/**
 * The alerts set on this phone are checked on the phone itself, by WorkManager, every [EVERY_MINUTES] minutes while
 * any is set and only with a network: fresh prices from the app's own sources, the rules of
 * [com.coinfolio.portfolio.data.alerts.AlertRules], and a notification for each alert that went off. Nothing is sent
 * anywhere but the price requests the app makes anyway.
 */
object PriceAlertWork {
    const val WORK = "price-alerts"

    /** WorkManager's least interval for periodic work. */
    const val EVERY_MINUTES = 15L

    const val CHANNEL = "price_alerts"
    const val NOTIFICATION_ID = 3101

    /** Called when alerts are set or removed and when another account signs in: checks run while any alert is set. */
    @JvmStatic fun schedule(c: Context) {
        val work = WorkManager.getInstance(c.applicationContext)
        if (AppContainer.of(c).alerts.alerts().isEmpty()) {
            work.cancelUniqueWork(WORK)
        } else {
            val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            val request = PeriodicWorkRequest.Builder(AlertWorker::class.java, EVERY_MINUTES, TimeUnit.MINUTES)
                .setConstraints(network).build()
            work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }

    /**
     * One check at [now]; false when the prices could not be had and [mayRetry] asks to try again later. Without the
     * permission to notify nothing is checked, so that no alert goes off unseen and then keeps quiet for a day.
     */
    @JvmStatic fun check(c: Context, mayRetry: Boolean, now: Long): Boolean {
        val book = AppContainer.of(c).alerts
        val alerts = book.alerts()
        val held = DailySummary.held(c)
        val ids = alerts.mapNotNullTo(HashSet()) { it.coin }
        val drawdowns = alerts.filter { it.kind == AlertKind.DRAWDOWN }
        // A drawdown also needs the coins held at its peak, to value them now if some were sold since.
        if (held != null && drawdowns.isNotEmpty()) ids += held.ids + drawdowns.flatMap { it.held?.keys.orEmpty() }
        if (ids.isEmpty() || !DailySummary.permitted(c)) return true
        val fetched = BackgroundPrices.fetch(AppContainer.of(c).priceProviders, ids, mayRetry)
        if (!fetched.retry) {
            val rates = held?.rates?.takeIf { it.isNotEmpty() } ?: Formats.rates
            val market = Market(fetched.fresh.orEmpty(), rates, held, held?.valueAt(fetched.fresh))
            for (check in book.check(market, now)) if (check.fired) notify(c, check)
        }
        return !fetched.retry
    }

    /**
     * Fresh prices in USD ({price, change}), [rates] in units of a currency per USD, the coins [held] in the portfolio
     * and its [value].
     */
    private class Market(
        private val fresh: Map<String, DoubleArray>,
        private val rates: Map<String, Double>,
        private val held: DailySummary.Held?,
        private val value: Double?,
    ) : AlertMarket {
        override fun price(coin: String, currency: String): Double? {
            val usd = fresh[coin]?.get(0) ?: return null
            val rate = if (currency == "USD") 1.0 else rates[currency]
            return rate?.let { usd * it }
        }

        override fun dayMove(coin: String): Double? = fresh[coin]?.get(1)?.takeUnless { it.isNaN() }

        override fun portfolio(): Double? = value

        override fun holdings(): Map<String, Double>? = held?.quantities

        override fun valueOf(holdings: Map<String, Double>): Double? = held?.valueOf(holdings, fresh)
    }

    private fun title(c: Context, a: PriceAlert, seen: Double): String {
        val coin = a.symbol.ifEmpty { a.coin.orEmpty() }
        return when (a.kind) {
            AlertKind.PRICE_ABOVE ->
                Texts.get(c, R.string.alert_price_above, coin, Formats.unitPriceIn(a.threshold, a.currency))
            AlertKind.PRICE_BELOW ->
                Texts.get(c, R.string.alert_price_below, coin, Formats.unitPriceIn(a.threshold, a.currency))
            AlertKind.DAY_MOVE -> Texts.get(c, R.string.alert_day_move, coin, Formats.signedPercent(seen))
            AlertKind.DRAWDOWN -> Texts.get(c, R.string.alert_drawdown, Formats.percent(seen))
        }
    }

    private fun text(c: Context, a: PriceAlert, seen: Double): String = when (a.kind) {
        AlertKind.PRICE_ABOVE, AlertKind.PRICE_BELOW ->
            Texts.get(c, R.string.alert_price_now, Formats.unitPriceIn(seen, a.currency))
        AlertKind.DAY_MOVE -> Texts.get(c, R.string.alert_day_move_set, Formats.percent(a.threshold))
        AlertKind.DRAWDOWN -> Texts.get(c, R.string.alert_drawdown_set, Formats.percent(a.threshold))
    }

    /** One notification per alert, replaced when the same alert goes off again; no amount on the lock screen. */
    private fun notify(c: Context, check: AlertCheck) {
        val seen = check.seen ?: return
        val a = check.alert
        val manager = c.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            val channel = NotificationChannel(CHANNEL, Texts.get(c, R.string.alerts_channel),
                NotificationManager.IMPORTANCE_HIGH)
            channel.description = Texts.get(c, R.string.alerts_channel_about)
            manager.createNotificationChannel(channel)
        }
        val app = Intent(c, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(c, 0, app, flags)
        val lockScreen = NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_stat_coinfolio)
            .setContentTitle(Texts.get(c, R.string.app_name)).setContentText(Texts.get(c, R.string.alert_went_off))
            .build()
        val text = text(c, a, seen)
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_coinfolio)
            .setColor(VogueTheme.LIGHT.primary)
            .setContentTitle(title(c, a, seen))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text + "\n" + Texts.get(c, R.string.alert_quiet_day)))
            .setContentIntent(open).setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(lockScreen)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        try {
            NotificationManagerCompat.from(c).notify("alert-${a.id}", NOTIFICATION_ID, n)
        } catch (ignored: SecurityException) {
            // The permission was taken back between the check and the notification.
        }
    }

    /** One periodic check; tried again later while the main price source fails, at most twice. */
    class AlertWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
        override fun doWork(): Result =
            if (check(applicationContext, runAttemptCount < 2, System.currentTimeMillis())) Result.success()
            else Result.retry()
    }
}
