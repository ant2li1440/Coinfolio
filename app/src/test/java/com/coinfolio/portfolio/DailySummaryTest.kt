package com.coinfolio.portfolio

import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The headline and the widget say their texts from the app's resources, so they are read with an application: in
 * Russian, the app's own language, unless a test says otherwise (a test application starts in the language of
 * Robolectric's en-US).
 *
 * What the portfolio's exchanges hold is kept in the snapshot as one sum and added to the value alone; a snapshot
 * without it (every one saved before) is read and stored as it always was.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DailySummaryTest {
    private val app = RuntimeEnvironment.getApplication()
    private val currency = Formats.currency
    private val rounded = Formats.rounded

    @Before fun russian() = AppLanguage.use(false)

    /** A widget drawn from a snapshot takes the snapshot's currency and rounding: they are put back. */
    @After fun restore() {
        Formats.currency = currency
        Formats.rounded = rounded
    }

    private fun widgetValue(): String =
        DailySummary.widgetViews(app).apply(app, FrameLayout(app)).findViewById<TextView>(R.id.widget_value)
            .text.toString()

    private fun stored() = app.getSharedPreferences("coinfolio_summary_v1", 0)

    /** Half a bitcoin bought for 25 000 and priced at 60 000, up 20 % in a day. */
    private val bitcoin = listOf(DailySummary.Coin("bitcoin", "BTC", 0.5, 25000.0, 0.0, 60000.0))
    private val up = mapOf("bitcoin" to 20.0)

    /** What the exchanges hold has no purchase price: it is in the value, not in the result or the day's move. */
    @Test fun theExchangesAddToTheValueAlone() {
        val records = DailySummary.evaluate(bitcoin, up)
        val s = DailySummary.evaluate(DailySummary.Counted(bitcoin, up, 12_345.67))
        assertEquals(30000.0 + 12_345.67, s.value!!, 1e-9)
        assertEquals(5000.0, s.profit!!, 0.0)
        assertEquals(records.today!!.change, s.today!!.change, 0.0)
        assertEquals(records.today!!.percent, s.today!!.percent)
        val none = DailySummary.evaluate(DailySummary.Counted(bitcoin, up))
        assertEquals("Without exchanges, the records' value to the bit", records.value!!, none.value!!, 0.0)
    }

    /** No coin recorded and exchanges that hold 1 500: that is the value; nothing moved, as no coin is recorded. */
    @Test fun exchangesAloneAreTheValue() {
        val s = DailySummary.evaluate(DailySummary.Counted(emptyList(), emptyMap(), 1_500.0))
        assertEquals(1_500.0, s.value!!, 0.0)
        assertEquals(0.0, s.profit!!, 0.0)
        assertNull(s.today)
    }

    @Test fun aCoinWithoutAPriceLeavesNoValueWithExchangesToo() {
        val unpriced = listOf(DailySummary.Coin("x", "X", 1.0, 10.0, 0.0, null))
        assertNull(DailySummary.evaluate(DailySummary.Counted(unpriced, emptyMap(), 500.0)).value)
    }

    /**
     * Old data, the new version, the same sums: a snapshot saved before exchanges were counted has no word of them,
     * and the widget says the value it said.
     */
    @Test fun aSnapshotSavedBeforeExchangesWereCountedSaysTheSameValue() {
        val old = "{\"uid\":\"uid-1\",\"hidden\":false,\"currency\":\"USD\",\"rounded\":false,\"rates\":{}," +
            "\"coins\":[{\"id\":\"bitcoin\",\"symbol\":\"BTC\",\"quantity\":0.5,\"cost\":25000," +
            "\"realized\":0,\"price\":60000}]}"
        stored().edit().putString("snapshot", old).putString("changes", "{}").putLong("pricedAt", 1_000L).commit()

        assertEquals(Formats.money(30_000.0), widgetValue())
        assertEquals(0.0, DailySummary.exchanges(app), 0.0)
    }

    /** Saved with no exchange, the snapshot is letter for letter what it was before exchanges were counted. */
    @Test fun withoutExchangesTheSnapshotIsStoredAsItAlwaysWas() {
        Formats.currency = "USD"
        Formats.rounded = false
        DailySummary.save(app, "uid-1", bitcoin, up, false, 1_000L)
        val before = stored().getString("snapshot", null)!!
        assertFalse(before, before.contains("exchanges"))
        DailySummary.clear(app)

        DailySummary.save(app, "uid-1", DailySummary.Counted(bitcoin, up, 0.0), false, 1_000L)

        assertEquals(before, stored().getString("snapshot", null))
        assertEquals(Formats.money(30_000.0), widgetValue())
    }

    /** With exchanges the snapshot keeps their sum next to the coins, and the widget adds it to the value. */
    @Test fun theSnapshotKeepsWhatTheExchangesHoldAndTheWidgetCountsIt() {
        Formats.currency = "USD"
        Formats.rounded = false
        DailySummary.save(app, "uid-1", DailySummary.Counted(bitcoin, up, 1_500.0), false, 1_000L)

        val json = JSONObject(stored().getString("snapshot", null)!!)
        assertEquals(1_500.0, json.getDouble("exchanges"), 0.0)
        assertEquals(1, json.getJSONArray("coins").length())
        assertEquals(1_500.0, DailySummary.exchanges(app), 0.0)
        assertEquals(Formats.money(31_500.0), widgetValue())
        // The coins of the alerts are the records' own, as before.
        assertEquals(30_000.0, DailySummary.held(app)!!.valueAt(emptyMap())!!, 0.0)
    }

    /**
     * The wallets of the portfolio shown last are worth 700 where they were worth 500: the exchanges' 1 000 stay. What
     * the wallets of other portfolios are worth is not counted, and a second reading replaces the first.
     */
    @Test fun whatTheWalletsAreWorthIsReplacedByWhatWasReadSince() {
        Formats.currency = "USD"
        Formats.rounded = false
        for (book in listOf(null, "trips")) {
            val counted = DailySummary.Counted(bitcoin, up, 1_500.0, DailySummary.Wallets(book, 500.0))
            DailySummary.save(app, "uid-1", counted, false, 1_000L)
            assertEquals("Counted once", Formats.money(31_500.0), widgetValue())
            for (worth in listOf(700.0, 0.0, 300.0)) {
                DailySummary.walletsRead(app) { place, _ -> if (place == book) worth else 9_000.0 }
                assertEquals(1_000.0 + worth, DailySummary.exchanges(app), 1e-9)
                assertEquals(Formats.money(31_000.0 + worth), widgetValue())
            }
            DailySummary.walletsRead(app) { place, _ -> if (place == book) 0.0 else 9_000.0 }
            assertEquals("No wallet is counted there any more", 1_000.0, DailySummary.exchanges(app), 1e-9)
        }
    }

    /** Coins of the wallets that are among the records are in the coins' value: the wallets are asked for the rest. */
    @Test fun theWalletsAreAskedForWhatIsNotAmongTheRecords() {
        val asked = ArrayList<Pair<String?, Map<String, Double>>>()
        for (stored in listOf(mapOf("bitcoin" to 0.4, "ethereum" to 2.0), emptyMap())) {
            val wallets = DailySummary.Wallets("trips", 500.0, stored)
            DailySummary.save(app, "uid-1", DailySummary.Counted(bitcoin, up, 1_500.0, wallets), false, 1_000L)
            repeat(2) {
                DailySummary.walletsRead(app) { book, among -> 600.0.also { asked += book to among } }
            }
            assertEquals(1_600.0, DailySummary.exchanges(app), 1e-9)
            assertEquals(List(2) { "trips" to stored }, asked.takeLast(2))
        }
    }

    /** Saved with no wallet counted, or before wallets were, or signed out: there is nothing to replace. */
    @Test fun aSnapshotWithoutWalletsStaysAsItIs() {
        DailySummary.walletsRead(app) { _, _ -> 700.0 }
        assertNull(stored().getString("snapshot", null))

        DailySummary.save(app, "uid-1", DailySummary.Counted(bitcoin, up, 1_500.0), false, 1_000L)
        val before = stored().getString("snapshot", null)!!
        assertFalse(before, before.contains("wallets"))
        DailySummary.walletsRead(app) { _, _ -> 700.0 }
        assertEquals(before, stored().getString("snapshot", null))
    }

    /** A sum that is no amount (a damaged snapshot) counts as none. */
    @Test fun aSumOfExchangesThatIsNoAmountCountsAsNone() {
        Formats.currency = "USD"
        Formats.rounded = false
        DailySummary.save(app, "uid-1", DailySummary.Counted(bitcoin, up, 1_500.0), false, 1_000L)
        for (odd in listOf<Any>(-5.0, "много", JSONObject.NULL)) {
            val json = JSONObject(stored().getString("snapshot", null)!!).put("exchanges", odd)
            stored().edit().putString("snapshot", json.toString()).commit()
            assertEquals("$odd", 0.0, DailySummary.exchanges(app), 0.0)
            assertEquals("$odd", Formats.money(30_000.0), widgetValue())
        }
    }

    @Test fun valueProfitAndMoveOfHeldCoins() {
        val coins = listOf(
            DailySummary.Coin("bitcoin", "BTC", 0.5, 25000.0, 0.0, 60000.0),
            DailySummary.Coin("ethereum", "ETH", 2.0, 5000.0, 300.0, 3000.0),
            // Sold out: only its realised profit remains.
            DailySummary.Coin("solana", "SOL", 0.0, 0.0, 120.0, 150.0),
        )
        val s = DailySummary.evaluate(coins, mapOf("bitcoin" to 20.0, "ethereum" to -4.0))
        assertEquals(36000.0, s.value!!, 1e-9)
        assertEquals(36000.0 - 30000.0 + 420.0, s.profit!!, 1e-9)
        // BTC was 50 000 a day ago: +5 000 on 0.5 BTC; ETH was 3125: −250 on 2 ETH.
        assertEquals(5000.0 - 250.0, s.today!!.change, 1e-6)
        assertEquals(listOf("BTC", "ETH"), s.today!!.movers.map { it.symbol })
    }

    /**
     * A coin sold out whose price is not known (taken off the market, or unknown to the fallback sources) is worth
     * nothing and still brings what its sales realised, as on the home page.
     */
    @Test fun aSoldOutCoinWithoutAPriceKeepsWhatItsSalesRealised() {
        val coins = listOf(
            DailySummary.Coin("bitcoin", "BTC", 0.5, 25000.0, 0.0, 60000.0),
            DailySummary.Coin("dogecoin", "DOGE", 0.0, 0.0, 420.0, null),
        )
        val s = DailySummary.evaluate(coins, mapOf("bitcoin" to 20.0))
        assertEquals(30000.0, s.value!!, 1e-9)
        assertEquals(30000.0 - 25000.0 + 420.0, s.profit!!, 1e-9)
        assertEquals(listOf("BTC"), s.today!!.movers.map { it.symbol })
    }

    @Test fun missingPriceMeansNoValue() {
        val s = DailySummary.evaluate(listOf(DailySummary.Coin("x", "X", 1.0, 10.0, 0.0, null)), emptyMap())
        assertNull(s.value)
        assertNull(s.today)
    }

    @Test fun hiddenHeadlineHasNoAmounts() {
        val t = Insights.today(listOf(Insights.Coin("bitcoin", "BTC", 1100.0, 900.0, 200.0, 100.0, 10.0)))!!
        val app = RuntimeEnvironment.getApplication()
        assertEquals("Портфель +10,00% за сутки · больше всего BTC +10,00%", DailySummary.headline(app, t, true))
    }

    /** Without a saved summary (no account has opened the app) the widget asks to sign in, in the app's language. */
    @Test fun theWidgetAsksToSignInInTheAppsLanguage() {
        val app = RuntimeEnvironment.getApplication()
        fun said(views: View, id: Int) = views.findViewById<TextView>(id).text.toString()
        val languages = listOf(
            Triple(false, "ПОРТФЕЛЬ", "Откройте Coinfolio и войдите"),
            Triple(true, "PORTFOLIO", "Open Coinfolio and sign in"),
        )
        try {
            for ((english, label, change) in languages) {
                AppLanguage.use(english)
                val views = DailySummary.widgetViews(app).apply(app, FrameLayout(app))
                assertEquals(label, said(views, R.id.widget_label))
                assertEquals("—", said(views, R.id.widget_value))
                assertEquals(change, said(views, R.id.widget_change))
            }
        } finally {
            AppLanguage.use(false)
        }
    }
}
