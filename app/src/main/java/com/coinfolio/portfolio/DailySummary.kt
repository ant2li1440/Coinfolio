package com.coinfolio.portfolio

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.coinfolio.portfolio.data.BackgroundPrices
import com.coinfolio.portfolio.data.ScreenPrivacy
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/**
 * Daily summary notification and the home-screen widget. Both work from a small snapshot of
 * the holdings kept only on this phone (quantities, cost basis, realised profit, and what the
 * portfolio's exchanges and wallets were worth when the app last read them) and fresh
 * prices; nothing is sent anywhere except the list of coin ids asked from CoinGecko.
 */
object DailySummary {
    private const val PREFS = "coinfolio_summary_v1"
    private const val CHANNEL = "daily_summary"
    private const val WORK_DAILY = "daily-summary"
    private const val WORK_REFRESH = "widget-refresh"

    /** The widget's refresh in the background while one is on the home screen (see [scheduleWidget]). */
    const val WORK_WIDGET = "widget-periodic"

    /** How often [scheduleWidget] refreshes the widget; WorkManager allows no less than 15 minutes. */
    const val WIDGET_HOURS = 1L
    private const val NOTIFICATION_ID = 3001

    /** In the snapshot: what the portfolio's exchanges were worth, in USD; absent when they hold nothing. */
    private const val EXCHANGES = "exchanges"

    /** In the snapshot: the part of [EXCHANGES] that is wallets, their portfolio's id and [Wallets.stored]. */
    private const val WALLETS = "wallets"
    private const val WALLETS_BOOK = "walletsBook"
    private const val WALLETS_STORED = "walletsStored"

    class Coin(
        val id: String,
        val symbol: String,
        val quantity: Double,
        val cost: Double,
        val realized: Double,
        val price: Double?,
    )

    /**
     * What a snapshot counts: the [coins] of the records with their 24-hour [changes] in percent, and what the
     * exchanges counted in the portfolio were worth when the app last read them, in USD ([exchanges]). The exchanges
     * add to the value alone, as on the home page: what they hold has no purchase price, so the result and the
     * day's move stay those of the records. [wallets] tells the part of [exchanges] that is wallets, null when none
     * is counted in the portfolio: it is read again in the background ([walletsRead]).
     */
    class Counted @JvmOverloads constructor(
        val coins: List<Coin>,
        val changes: Map<String, Double>,
        val exchanges: Double = 0.0,
        val wallets: Wallets? = null,
    )

    /**
     * The wallets counted in the portfolio [book] (null: the main one) were [worth] so much, in USD, over the coins of
     * theirs that are among the portfolio's records ([stored]: how much of each, by coin id).
     */
    class Wallets @JvmOverloads constructor(
        val book: String?,
        val worth: Double,
        val stored: Map<String, Double> = emptyMap(),
    )

    class State(val value: Double?, val profit: Double?, val today: Insights.Today?)

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---- settings

    @JvmStatic fun enabled(c: Context) = prefs(c).getBoolean("enabled", false)

    @JvmStatic fun time(c: Context): LocalTime = LocalTime.of(prefs(c).getInt("hour", 9), prefs(c).getInt("minute", 0))

    @JvmStatic fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("enabled", on).apply()
        schedule(c, true)
    }

    @JvmStatic fun setTime(c: Context, hour: Int, minute: Int) {
        prefs(c).edit().putInt("hour", hour).putInt("minute", minute).apply(); schedule(c, true)
    }

    /** Android 13+ asks the user before an app may post notifications. */
    @JvmStatic fun permitted(c: Context) = (Build.VERSION.SDK_INT < 33 ||
        c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
        NotificationManagerCompat.from(c).areNotificationsEnabled()

    // ---- snapshot

    /** Called by the app whenever the portfolio is fully valued; cheap when nothing changed. */
    @JvmStatic fun save(
        c: Context,
        uid: String,
        coins: List<Coin>,
        changes: Map<String, Double>,
        hidden: Boolean,
        updatedAt: Long,
    ) = save(c, uid, Counted(coins, changes), hidden, updatedAt)

    /**
     * [save] with what the portfolio's exchanges hold ([Counted.exchanges]); a snapshot without exchanges is stored
     * as it always was.
     */
    @JvmStatic fun save(c: Context, uid: String, counted: Counted, hidden: Boolean, updatedAt: Long) {
        val json = JSONObject().put("uid", uid).put("hidden", hidden).put("currency", Formats.currency)
            .put("rounded", Formats.rounded).put("rates", JSONObject(Formats.rates as Map<*, *>))
        json.put("coins", coinsJson(counted.coins))
        if (counted.exchanges > 0) json.put(EXCHANGES, counted.exchanges)
        counted.wallets?.let {
            json.put(WALLETS, it.worth).putOpt(WALLETS_BOOK, it.book)
            if (it.stored.isNotEmpty()) json.put(WALLETS_STORED, JSONObject(it.stored as Map<*, *>))
        }
        val text = json.toString()
        val moves = JSONObject(counted.changes as Map<*, *>).toString()
        val p = prefs(c)
        if (text == p.getString("snapshot", null) && moves == p.getString("changes", null)) return
        p.edit().putString("snapshot", text).putString("changes", moves).putLong("pricedAt", updatedAt).apply()
        PortfolioWidget.updateAll(c)
    }

    /** The holdings as stored in the snapshot; the same layout [Snapshot] reads back. */
    private fun coinsJson(coins: List<Coin>) = JSONArray().apply {
        for (coin in coins) {
            put(JSONObject().put("id", coin.id).put("symbol", coin.symbol).put("quantity", coin.quantity)
                .put("cost", coin.cost).put("realized", coin.realized).put("price", coin.price ?: JSONObject.NULL))
        }
    }

    /** The last stored 24-hour changes in percent; empty when none or unreadable. */
    private fun storedChanges(c: Context, into: MutableMap<String, Double>) {
        val raw = prefs(c).getString("changes", null) ?: return
        try {
            val o = JSONObject(raw)
            for (k in o.keys()) into[k] = o.getDouble(k)
        } catch (ignored: org.json.JSONException) {}
    }

    /**
     * The eye, from whichever page it is tapped: the widget hides its amounts, or shows them again, at once, not only
     * once the home page is drawn again. Without a snapshot (signed out) there is nothing to hide.
     */
    @JvmStatic fun setHidden(c: Context, hidden: Boolean) {
        val snap = load(c) ?: return
        prefs(c).edit().putString("snapshot", snap.json.put("hidden", hidden).toString()).apply()
        PortfolioWidget.updateAll(c)
    }

    /** Sign-out: forget the holdings and show the signed-out widget. */
    @JvmStatic fun clear(c: Context) {
        val p = prefs(c)
        if (!p.contains("snapshot")) return
        p.edit().remove("snapshot").remove("pricedAt").remove("changes").apply()
        PortfolioWidget.updateAll(c)
    }

    private class Snapshot(val json: JSONObject) {
        val hidden = json.optBoolean("hidden")
        val coins: List<Coin> = json.optJSONArray("coins")?.let { a ->
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Coin(o.getString("id"), o.getString("symbol"), o.getDouble("quantity"), o.getDouble("cost"),
                    o.optDouble("realized", 0.0), if (o.isNull("price")) null else o.getDouble("price"))
            }
        } ?: emptyList()

        /** What the portfolio's exchanges were worth; 0 in a snapshot without them (and in every older one). */
        val exchanges: Double = json.optDouble(EXCHANGES, 0.0).takeIf { it.isFinite() && it > 0 } ?: 0.0

        /** Apply the display currency and rounding the user chose in the app. */
        fun applyFormats() {
            Formats.currency = json.optString("currency", "USD")
            Formats.rounded = json.optBoolean("rounded")
            val r = json.optJSONObject("rates")
            if (r != null && Formats.rates.isEmpty()) {
                Formats.rates = r.keys().asSequence().associateWith { r.getDouble(it) }
            }
        }
    }

    private fun load(c: Context): Snapshot? = prefs(c).getString("snapshot", null)?.let {
        try { Snapshot(JSONObject(it)) } catch (e: org.json.JSONException) { null }
    }

    /**
     * Value, total result and the 24-hour move on the coins held now. [changes] are 24-hour
     * price changes in percent; a coin without one simply does not take part in the move.
     * A coin sold out is worth nothing with or without a price, and what its sales realised stays
     * in the result, as on the home page (PortfolioAnalytics).
     */
    @JvmStatic fun evaluate(coins: List<Coin>, changes: Map<String, Double>): State {
        var value = 0.0; var profit = 0.0; var complete = true
        val moved = ArrayList<Insights.Coin>()
        for (coin in coins) {
            val price = coin.price
            if (price == null && coin.quantity > 0) { complete = false; continue }
            val worth = if (price == null) 0.0 else coin.quantity * price
            value += worth; profit += worth - coin.cost + coin.realized
            val pc = changes[coin.id]
            val change = if (pc != null && pc.isFinite() && pc > -100) worth * (1 - 1 / (1 + pc / 100)) else null
            if (coin.quantity > 0) {
                val result = worth - coin.cost + coin.realized
                val percent = if (change != null) pc else null
                moved += Insights.Coin(coin.id, coin.symbol, worth, coin.cost, result, change, percent)
            }
        }
        return State(if (complete) value else null, if (complete) profit else null, Insights.today(moved))
    }

    /**
     * [evaluate] of the records' coins, with what the exchanges hold added to the value alone ([Counted.exchanges]):
     * the widget and the daily summary say the value the home page says.
     */
    @JvmStatic fun evaluate(counted: Counted): State {
        val records = evaluate(counted.coins, counted.changes)
        return State(records.value?.plus(counted.exchanges), records.profit, records.today)
    }

    /**
     * What the stored snapshot counts of exchanges, in USD: 0 without a snapshot or without exchanges in it. The app
     * asks so that a portfolio left with no coin and no exchange stops showing what an exchange held.
     */
    @JvmStatic fun exchanges(c: Context): Double = load(c)?.exchanges ?: 0.0

    /**
     * The wallets were read in the background: [worth] tells what those counted in a portfolio (null: the main one)
     * are worth now, in USD, over how much of each coin of theirs its records account for. The widget and the daily
     * summary count that in place of what they were worth before. A snapshot without wallets stays as it is.
     */
    fun walletsRead(c: Context, worth: (String?, Map<String, Double>) -> Double) {
        val snap = load(c) ?: return
        val before = snap.json.optDouble(WALLETS).takeIf { it.isFinite() } ?: return
        val stored = snap.json.optJSONObject(WALLETS_STORED)
            ?.let { all -> all.keys().asSequence().associateWith { all.optDouble(it, 0.0) } }
        val now = worth(snap.json.optString(WALLETS_BOOK).ifEmpty { null }, stored.orEmpty())
        val json = snap.json.put(WALLETS, now).put(EXCHANGES, snap.exchanges - before + now)
        prefs(c).edit().putString("snapshot", json.toString()).apply()
        PortfolioWidget.updateAll(c)
    }

    /** Fresh prices into the snapshot; returns the new state (stored prices when offline). */
    private fun refresh(c: Context, snap: Snapshot, fresh: Map<String, DoubleArray>?): State {
        val coins = snap.coins.map { coin ->
            val price = fresh?.get(coin.id)?.get(0)
            if (price == null) coin else Coin(coin.id, coin.symbol, coin.quantity, coin.cost, coin.realized, price)
        }
        val changes = HashMap<String, Double>()
        if (fresh != null) {
            for ((id, q) in fresh) if (!q[1].isNaN()) changes[id] = q[1]
            val json = snap.json
            json.put("coins", coinsJson(coins))
            prefs(c).edit().putString("snapshot", json.toString()).putLong("pricedAt", System.currentTimeMillis())
                .putString("changes", JSONObject(changes as Map<*, *>).toString()).apply()
        } else {
            storedChanges(c, changes)
        }
        return evaluate(Counted(coins, changes, snap.exchanges))
    }

    /** Whether the amounts are hidden outside the app: by the eye, or by the choice on «Безопасность». */
    private fun hidden(c: Context, snap: Snapshot): Boolean = snap.hidden || ScreenPrivacy.of(c).hidesOutside

    private fun current(c: Context): Pair<Snapshot, State>? {
        val snap = load(c) ?: return null
        snap.applyFormats()
        val changes = HashMap<String, Double>()
        storedChanges(c, changes)
        return snap to evaluate(Counted(snap.coins, changes, snap.exchanges))
    }

    /**
     * The coins of the portfolio last shown in the app and the rates it had then, for checks made in the background
     * (price alerts); null before the app has shown a portfolio on this phone.
     */
    @JvmStatic fun held(c: Context): Held? = load(c)?.let { snap ->
        val r = snap.json.optJSONObject("rates")
        Held(snap.coins, r?.keys()?.asSequence()?.associateWith { r.getDouble(it) } ?: emptyMap())
    }

    /** See [held]; [rates] are units of a currency per USD. */
    class Held(private val coins: List<Coin>, val rates: Map<String, Double>) {
        val ids: Set<String> get() = coins.mapTo(HashSet()) { it.id }

        /** How much of each coin is held, by coin id; coins sold out are left out. */
        val quantities: Map<String, Double> get() = coins.filter { it.quantity > 0 }.associate { it.id to it.quantity }

        /**
         * What [quantities] (such as [Held.quantities] of an earlier snapshot) are worth in USD at [fresh] prices, a
         * coin without one at its stored price; null while a coin of them has no price at all.
         */
        fun valueOf(quantities: Map<String, Double>, fresh: Map<String, DoubleArray>): Double? {
            val stored = coins.associate { it.id to it.price }
            var value = 0.0
            for ((id, quantity) in quantities) value += quantity * (fresh[id]?.get(0) ?: stored[id] ?: return null)
            return value
        }

        /**
         * The portfolio's value in USD at [fresh] prices ({price, change}; a coin without one keeps its stored price),
         * as the widget counts it; null without fresh prices, or while a coin held has no price at all.
         */
        fun valueAt(fresh: Map<String, DoubleArray>?): Double? = fresh?.let { f ->
            val priced = coins.map { coin ->
                f[coin.id]?.let { Coin(coin.id, coin.symbol, coin.quantity, coin.cost, coin.realized, it[0]) } ?: coin
            }
            evaluate(priced, emptyMap()).value
        }
    }

    // ---- notification

    /** "Портфель +$50,00 (+2,5%) · больше всего BTC +10%", or percentages only in hidden mode. */
    @JvmStatic fun headline(c: Context, t: Insights.Today, hidden: Boolean): String =
        if (!hidden) Insights.todayLine(c, t)
        else Texts.get(c, R.string.portfolio_change_hidden, t.percent?.let { Formats.signedPercent(it) } ?: "") +
            (t.movers.firstOrNull()?.changeTodayPercent?.let {
                Texts.get(c, R.string.moved_most, "${t.movers.first().symbol} ${Formats.signedPercent(it)}")
            } ?: "")

    private fun notify(c: Context, snap: Snapshot, state: State) {
        val today = state.today ?: return
        if (!permitted(c)) return
        val manager = c.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            val importance = NotificationManager.IMPORTANCE_DEFAULT
            val channel = NotificationChannel(CHANNEL, Texts.get(c, R.string.daily_summary), importance)
            channel.description = Texts.get(c, R.string.daily_summary_channel_about)
            manager.createNotificationChannel(channel)
        }
        val hidden = hidden(c, snap)
        val head = headline(c, today, hidden)
        val details = StringBuilder(head).append('\n')
        if (!hidden && state.value != null) {
            details.append(Texts.get(c, R.string.value_is, Formats.money(state.value)))
            state.profit?.let { details.append(Texts.get(c, R.string.result_part, Formats.signedMoney(it))) }
            details.append('\n')
        }
        details.append(Insights.todayStory(c, today))
        val app = Intent(c, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(c, 0, app, flags)
        val lockScreen = NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_stat_coinfolio)
            .setContentTitle(Texts.get(c, R.string.app_name)).setContentText(Texts.get(c, R.string.daily_summary_ready))
            .build()
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_coinfolio)
            .setColor(VogueTheme.LIGHT.primary)
            .setContentTitle(Texts.get(c, R.string.summary_24h))
            .setContentText(head)
            .setStyle(NotificationCompat.BigTextStyle().bigText(details.toString().trim()))
            .setContentIntent(open).setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(lockScreen)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        try { NotificationManagerCompat.from(c).notify(NOTIFICATION_ID, n) } catch (denied: SecurityException) {}
        prefs(c).edit().putLong("notifiedAt", System.currentTimeMillis()).apply()
    }

    // ---- scheduling

    /** [reset]: settings changed, so the next run moves to the new time. */
    @JvmStatic fun schedule(c: Context, reset: Boolean) {
        val work = WorkManager.getInstance(c.applicationContext)
        if (!enabled(c)) { work.cancelUniqueWork(WORK_DAILY); return }
        val now = ZonedDateTime.now()
        var next = now.with(time(c)).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val request = PeriodicWorkRequest.Builder(SummaryWorker::class.java, 1, TimeUnit.DAYS)
            .setInitialDelay(Duration.between(now, next).toMillis(), TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(Data.Builder().putBoolean("notify", true).build())
            .build()
        work.enqueueUniquePeriodicWork(WORK_DAILY,
            if (reset) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE else ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Widget asked for fresh numbers. */
    @JvmStatic fun refreshSoon(c: Context) {
        if (load(c) == null) return
        val request = OneTimeWorkRequest.Builder(SummaryWorker::class.java)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(c.applicationContext).enqueueUniqueWork(WORK_REFRESH, ExistingWorkPolicy.KEEP, request)
    }

    /**
     * While a widget is on the home screen its numbers are refreshed in the background by WorkManager alone: every
     * [WIDGET_HOURS] hours, only with a network and when the battery is not low; with no widget left nothing is
     * refreshed. Called when a widget is added or updated and when the app starts (for widgets placed before this
     * version); a refresh already scheduled is kept, not moved.
     */
    @JvmStatic fun scheduleWidget(c: Context) {
        if (!PortfolioWidget.placed(c)) { stopWidgetRefresh(c); return }
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true).build()
        val request = PeriodicWorkRequest.Builder(SummaryWorker::class.java, WIDGET_HOURS, TimeUnit.HOURS)
            .setConstraints(constraints).build()
        WorkManager.getInstance(c.applicationContext)
            .enqueueUniquePeriodicWork(WORK_WIDGET, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** The last widget left the home screen: its background refresh stops. */
    @JvmStatic fun stopWidgetRefresh(c: Context) {
        WorkManager.getInstance(c.applicationContext).cancelUniqueWork(WORK_WIDGET)
    }

    class SummaryWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
        override fun doWork(): Result {
            val c = applicationContext
            val snap = load(c) ?: return Result.success()
            snap.applyFormats()
            val ids = snap.coins.map { it.id }.toSet()
            // A portfolio of exchanges alone has no coin to price: it stays as the app last read its exchanges.
            val fetched = if (ids.isEmpty()) {
                BackgroundPrices.Fetched(false, null)
            } else {
                BackgroundPrices.fetch(AppContainer.of(c).priceProviders, ids, runAttemptCount < 2)
            }
            if (fetched.retry) return Result.retry()
            val state = refresh(c, snap, fetched.fresh)
            PortfolioWidget.updateAll(c)
            // A periodic run that is late or repeated must not post twice in one day.
            val last = prefs(c).getLong("notifiedAt", 0)
            val due = System.currentTimeMillis() - last > 18 * 3_600_000L
            if (inputData.getBoolean("notify", false) && enabled(c) && due) notify(c, snap, state)
            return Result.success()
        }
    }

    // ---- widget

    @JvmStatic fun widgetViews(c: Context): RemoteViews {
        val dark = AuroraTheme.isDark(c)
        val t = if (dark) VogueTheme.DARK else VogueTheme.LIGHT
        val v = RemoteViews(c.packageName, R.layout.widget_portfolio)
        val background = if (dark) R.drawable.widget_background_dark else R.drawable.widget_background_light
        v.setInt(R.id.widget_root, "setBackgroundResource", background)
        v.setInt(R.id.widget_root, "setLayoutDirection", AppLanguage.direction())
        v.setTextColor(R.id.widget_brand, t.textPrimary)
        v.setTextColor(R.id.widget_label, t.textSecondary)
        v.setTextColor(R.id.widget_value, t.textPrimary)
        v.setTextColor(R.id.widget_updated, t.textSecondary)
        v.setInt(R.id.widget_rule, "setBackgroundColor", t.gold)
        val open = PendingIntent.getActivity(c, 1, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        v.setOnClickPendingIntent(R.id.widget_root, open)
        val pair = current(c)
        if (pair == null) {
            v.setTextViewText(R.id.widget_label, Texts.get(c, R.string.portfolio_caps))
            v.setTextViewText(R.id.widget_value, Texts.get(c, R.string.no_value))
            v.setTextViewText(R.id.widget_change, Texts.get(c, R.string.open_and_sign_in))
            v.setTextColor(R.id.widget_change, t.textSecondary)
            v.setViewVisibility(R.id.widget_updated, View.GONE)
            return v
        }
        val (snap, state) = pair
        v.setTextViewText(R.id.widget_label, Texts.get(c, R.string.portfolio_value_caps))
        val hidden = hidden(c, snap)
        val value = if (hidden) "••••••"
        else state.value?.let { Formats.money(it) } ?: Texts.get(c, R.string.no_valuation_lower)
        v.setTextViewText(R.id.widget_value, value)
        val today = state.today
        if (today == null) {
            v.setTextViewText(R.id.widget_change, Texts.get(c, R.string.change_24h_no_data))
            v.setTextColor(R.id.widget_change, t.textSecondary)
        } else {
            val amount = if (hidden) "" else Formats.signedMoney(today.change) + "  "
            val percent = today.percent?.let { Formats.signedPercent(it) } ?: ""
            v.setTextViewText(R.id.widget_change, Texts.get(c, R.string.change_24h, amount + percent))
            v.setTextColor(R.id.widget_change, if (today.change < 0) t.danger else t.success)
        }
        val at = prefs(c).getLong("pricedAt", 0)
        v.setViewVisibility(R.id.widget_updated, if (at > 0) View.VISIBLE else View.GONE)
        if (at > 0) {
            val local = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault())
            val clock = DateTimeFormatter.ofPattern("HH:mm").format(local)
            v.setTextViewText(R.id.widget_updated, Texts.get(c, R.string.updated_at, clock))
        }
        return v
    }
}

/** Home-screen widget: portfolio value and its 24-hour move, from the on-device snapshot. */
class PortfolioWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        manager.updateAppWidget(ids, DailySummary.widgetViews(context))
        DailySummary.refreshSoon(context)
        DailySummary.scheduleWidget(context)
    }

    override fun onDisabled(context: Context) = DailySummary.stopWidgetRefresh(context)

    companion object {
        @JvmStatic fun updateAll(c: Context) {
            val manager = AppWidgetManager.getInstance(c) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(c, PortfolioWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, DailySummary.widgetViews(c))
        }

        /** Whether a widget of the app is on the home screen. */
        @JvmStatic fun placed(c: Context): Boolean {
            val manager = AppWidgetManager.getInstance(c) ?: return false
            return manager.getAppWidgetIds(ComponentName(c, PortfolioWidget::class.java)).isNotEmpty()
        }
    }
}
