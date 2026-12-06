package com.coinfolio.portfolio

import android.content.SharedPreferences
import android.os.Looper
import androidx.activity.ComponentActivity
import com.coinfolio.portfolio.data.AutomaticHistory
import com.coinfolio.portfolio.domain.Portfolio
import java.io.IOException
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.function.BooleanSupplier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** A history download that hangs is given up a fixed time after it started, so the next request can run. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HistoryDownloadsTest {
    private val controller: ActivityController<ComponentActivity> =
        Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val prefs: SharedPreferences = activity.getSharedPreferences("history-downloads-test", 0)
    private var renders = 0
    private val purchases = listOf(Portfolio.Purchase("p1", "bitcoin", 0.5, 60000.0, "2025-10-01", 30000.0))
    private val chartPanel = ChartPanel(activity, kit, motion, object : ChartPanel.Host {
        override fun amountsHidden() = false
        override fun symbols(ids: List<String>) = ids.joinToString(", ") { it.uppercase() }
        override fun symbol(coin: String) = "BTC"
        override fun render() = Unit
        override fun show(dialog: android.app.Dialog) = Unit
    })
    private val history = HistoryCharts(activity, kit, object : HistoryCharts.Host {
        override fun foreground() = true
        override fun amountsHidden() = false
        override fun ledgerReady() = true
        override fun session() = BooleanSupplier { true }
        override fun backups(): LocalBackups? = null
        override fun uid() = "history-downloads-test"
        override fun purchases() = purchases
        override fun operations() = emptyList<Portfolio.BalanceOperation>()
        override fun quotes() = mapOf("bitcoin" to 68400.0)
        override fun quoteTime() = 1_770_000_000_000L
        override fun symbols(ids: List<String>) = ids.joinToString(", ") { it.uppercase() }
        override fun chart() = chartPanel
        override fun preferences() = prefs
        override fun render() { renders++ }
        override fun requestRender() { renders++ }
        override fun toast(message: String) = Unit
    })
    private val downloads = history.downloads()

    /** Holds every page request until the test ends: the provider never answers. */
    private val answer = CountDownLatch(1)
    private val asked = CountDownLatch(1)

    @After fun release() {
        answer.countDown()
        if (!activity.isDestroyed) controller.pause().stop().destroy()
    }

    private fun field(name: String): Any? =
        HistoryDownloads::class.java.getDeclaredField(name).apply { isAccessible = true }.get(downloads)

    private fun hang() {
        HistoryDownloads::class.java.getDeclaredField("historyGatewayOverride").apply { isAccessible = true }
            .set(downloads, AutomaticHistory.Gateway { _ ->
                asked.countDown()
                try {
                    answer.await()
                } catch (stopped: InterruptedException) {
                    throw IOException("cancelled", stopped)
                }
                emptyMap()
            })
    }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun aDownloadThatHangsIsGivenUpAtItsDeadline() {
        hang()
        downloads.request(1_770_000_000_000L, "k1", false)
        assertTrue("The provider was asked", asked.await(10, TimeUnit.SECONDS))
        pass(DEADLINE - 1)
        assertNotNull("Still waiting just before the deadline", field("historyDownload"))
        assertNull(field("downloadedHistoryKey"))
        pass(1)
        assertNull(field("historyDownload"))
        assertEquals("k1", field("downloadedHistoryKey"))
        assertEquals(AutomaticHistory.Status.CONTINUE, field("historyStatus"))
    }

    private companion object {
        /** HistoryDownloads gives a download its session limit and 22 seconds more. */
        const val DEADLINE = AutomaticHistory.MAX_SESSION_MILLIS + 22_000
    }
}
