package com.coinfolio.portfolio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.data.SymbolCoin
import com.coinfolio.portfolio.domain.AssetList
import com.coinfolio.portfolio.domain.ExchangeBalance
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.kit.DrawnRow
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.Collections
import java.util.function.IntFunction
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.annotation.GraphicsMode

/**
 * The sign of an asset an exchange holds that is no coin the app knows (NEWT here): its row asks for a logo by its
 * ticker and the price the exchange gives, shows the logo once it is on the phone, and is not counted as any coin.
 * (The letter it shows until then is in the pictures of the home page.) No network: a stand-in answers for CoinGecko.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TickerRowLogoTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val model = PortfolioViewModel(SavedStateHandle(), AppContainer.of(activity).settings)
        .apply { sort = PortfolioAnalytics.SORT_SHARE }
    private val kept = activity.getSharedPreferences("coinfolio-public-logo-urls-v1", Context.MODE_PRIVATE)

    /** What Binance holds: NEWT, at [price] USD each, and what else is [held] there. */
    private var price: Double? = NEWT_PRICE
    private var held = emptyList<ExchangeBalance>()

    /** CoinGecko's stand-in: two coins share NEWT; what it was asked is kept. */
    private val web = object : LogoWeb {
        val asked: MutableList<String> = Collections.synchronizedList(mutableListOf<String>())

        override fun coins(ids: Collection<String>): Map<String, String> = emptyMap<String, String>()
            .also { asked += "coins $ids" }

        override fun tickers(tickers: Collection<String>): List<SymbolCoin> {
            asked += "tickers $tickers"
            return listOf(
                SymbolCoin("newt", "other-newt", OTHER_PRICE, 40, url("other")),
                SymbolCoin("newt", "newton-protocol", NEWT_PRICE, 1300, url("newton")),
            )
        }

        override fun coin(id: String): String? = null.also { asked += "coin $id" }
    }

    @Before fun russian() = AppLanguage.use(false)

    @After fun close() {
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    private fun url(name: String) = "https://coin-images.coingecko.com/coins/images/7/large/$name.png"

    private fun rows(kit: ViewKit) = PortfolioRows(activity, kit, motion, object : PortfolioRows.Host {
        override fun amountsHidden() = false
        override fun ledgerReady() = true
        override fun snapshot(): PortfolioAnalytics.Snapshot =
            PortfolioAnalytics.calculate(Portfolio.holdings(emptyList()), emptyMap(), emptyMap())
        override fun assets(): AssetList = AssetList.of(
            snapshot(),
            listOf(ExchangeBalance("binance", "NEWT", HELD, price)) + held,
            { null },
            emptyMap(),
        )
        override fun model() = model
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun quotes() = emptyMap<String, Double>()
        override fun history(coin: String): BalanceRecorder.AssetHistoryState? = null
        override fun privateMessage(message: String) = message
        override fun list(): RowsList? = null
        override fun showRows(count: Int, makeRow: IntFunction<DrawnRow>) = Unit
        override fun screen() = 0
        override fun scrollIdle() = true
        override fun openAsset(coin: String) = Unit
        override fun render() = Unit
    })

    /** The row of NEWT, with its logo from [logos], on screen. */
    private fun shown(logos: CoinLogoLoader): View {
        val kit = ViewKit(activity, motion, logos) { false }.apply { setPalette(AuroraTheme.light()) }
        val column = partsView(activity, partsOf { rows(kit).addTo(it) })
        activity.setContentView(column)
        settle()
        return column
    }

    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Waits, with the page running, until [done] or about five seconds. */
    private fun waitFor(done: () -> Boolean) {
        var waited = 0
        while (!done() && waited < WAIT_STEPS) {
            Thread.sleep(STEP_MS)
            settle()
            waited++
        }
    }

    /** Two coins share NEWT: the row asks by the ticker, and the price the exchange gives picks the coin. */
    @Test fun theRowAsksForTheLogoByItsTickerAndItsExchangesPrice() {
        val logos = CoinLogoLoader(activity, web, 0)
        try {
            val column = shown(logos)
            waitFor { kept.contains(KEY) }
            assertEquals(listOf("tickers [NEWT]"), web.asked)
            assertEquals(url("newton"), kept.getString(KEY, null))
            // The picture itself is not on the phone (no network here): the row keeps its letter and says no logo.
            assertFalse("Логотип NEWT" in UiNodes.descriptions(column))
        } finally {
            logos.close()
        }
    }

    /**
     * The rows of a page ask together: one request for the tickers of all of them, not one for each (which ran into
     * CoinGecko's limit and left some coins without a logo).
     */
    @Test fun theRowsOfAPageAskInOneRequest() {
        held = listOf(ExchangeBalance("binance", "ETHW", HELD, null), ExchangeBalance("binance", "SOLO", HELD, null))
        val logos = CoinLogoLoader(activity, web, GATHER_MS)
        try {
            shown(logos)
            waitFor { web.asked.isNotEmpty() }
            settle()
            assertEquals(1, web.asked.size)
            assertEquals(setOf("ETHW", "NEWT", "SOLO"), web.asked.single().removePrefix("tickers [").removeSuffix("]")
                .split(", ").toSet())
        } finally {
            logos.close()
        }
    }

    /** Unpriced, a ticker that two coins share gets no logo: the app does not guess. */
    @Test fun anUnpricedTickerThatCoinsShareGetsNoLogo() {
        price = null
        val logos = CoinLogoLoader(activity, web, 0)
        try {
            shown(logos)
            waitFor { web.asked.isNotEmpty() }
            settle()
            assertEquals(listOf("tickers [NEWT]"), web.asked)
            assertNull(kept.getString(KEY, null))
        } finally {
            logos.close()
        }
    }

    /** Once the picture is on the phone the row shows it, said as «Логотип NEWT», and asks CoinGecko nothing. */
    @Test fun aLogoOnThePhoneIsShownAndSaid() {
        val cache = File(activity.cacheDir, "coinfolio-logos-v1").apply { mkdirs() }
        val logo = Bitmap.createBitmap(LOGO_PIXELS, LOGO_PIXELS, Bitmap.Config.ARGB_8888).apply { eraseColor(LOGO) }
        FileOutputStream(File(cache, "~NEWT.img")).use { logo.compress(Bitmap.CompressFormat.PNG, FULL, it) }
        val logos = CoinLogoLoader(activity, web, 0)
        try {
            val column = shown(logos)
            waitFor { "Логотип NEWT" in UiNodes.descriptions(column) }
            assertTrue("the logo is said", "Логотип NEWT" in UiNodes.descriptions(column))
            assertEquals(emptyList<String>(), web.asked)
        } finally {
            logos.close()
        }
    }

    /** The sign of an asset without a logo is the first letter (or digit) of its ticker. */
    @Test fun theSignWithoutALogoIsTheFirstLetterOfTheTicker() {
        assertEquals("N", PortfolioRows.firstLetter("NEWT"))
        assertEquals("1", PortfolioRows.firstLetter(" 1INCH "))
        assertEquals("\uD83D\uDE80", PortfolioRows.firstLetter("\uD83D\uDE80MOON"))
        assertNull(PortfolioRows.firstLetter(""))
        assertNull(PortfolioRows.firstLetter("  "))
        assertNull(PortfolioRows.firstLetter(null))
    }

    private companion object {
        const val KEY = "exchange:NEWT"
        const val HELD = 300.0
        const val NEWT_PRICE = 0.03
        const val OTHER_PRICE = 5.0
        val LOGO = Color.rgb(255, 0, 255)
        const val LOGO_PIXELS = 64
        const val FULL = 100
        const val GATHER_MS = 300L
        const val SETTLE_STEPS = 10
        const val STEP_MS = 50L
        const val WAIT_STEPS = 100
    }
}
