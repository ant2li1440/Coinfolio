package com.coinfolio.portfolio

import android.os.Looper
import android.view.View
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.PriceChain
import com.coinfolio.portfolio.data.wallets.AddressReading
import com.coinfolio.portfolio.data.wallets.Holding
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.NetworkReading
import com.google.firebase.FirebaseApp
import java.math.BigDecimal
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * «Адреса» on the home page, in the real MainActivity with the fixture's portfolio and a connected Binance, the nodes
 * and the prices replaced by fakes (a Bitcoin address holds 0.5 BTC): under the coins each followed address has a row
 * with what it was worth when last read, which opens «Биржи»; the rest of the home page, its value first, is as
 * without it. Until the ledger is loaded there is none. A refresh that ends while the home page is shown draws it
 * again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HomeAddressesTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val activity get() = controller.get()
    private val repository get() = AppContainer.of(activity).walletRepository

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
        AppContainer.of(activity).replaceWalletNetwork(
            { AddressReading(AT, listOf(NetworkReading.Read(Network.BITCOIN, listOf(Holding(BTC, HALF))))) },
            { ids ->
                val usd = mapOf("bitcoin" to BTC_USD).filterKeys { it in ids }
                PriceChain.Answer(CoinGeckoClient.MarketSnapshot(usd, emptyMap()), null)
            },
            Dispatchers.Unconfined,
        )
    }

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The home page drawn now, with the amounts [hidden] or shown. */
    private fun home(hidden: Boolean = false): View {
        fixture.set("balancesHidden", hidden)
        fixture.set("selectedSection", "portfolio")
        fixture.set("selectedCoinId", null)
        fixture.invoke("render")
        idle()
        return page()
    }

    /** The page on screen now, not drawn anew. */
    private fun page() = fixture.get("pageView") as View

    private fun texts(root: View) = UiNodes.texts(root).map { it.value }

    /** The control described as starting with [start], or null. */
    private fun control(root: View, start: String) = UiNodes.all(root).firstOrNull { it.description.startsWith(start) }

    /** Follows the Bitcoin address as «Cold» and reads it. */
    private fun followAndRead() {
        repository.follow(GENESIS, "Cold")
        runBlocking { repository.refresh() }
    }

    @Test fun aFollowedAddressIsShownUnderTheCoinsAndOpensTheExchanges() {
        followAndRead()
        val root = home()
        val texts = texts(root)
        assertTrue(texts.toString(), texts.indexOf("Адреса") > texts.indexOf("Проданные монеты"))
        val address = control(root, "Cold: ")
        assertEquals("Cold: \$46 240,25. обновлено ${ExchangesScreen.clock(AT)}", address?.description)
        assertTrue(address!!.click())
        idle()
        assertEquals("exchanges", fixture.get("selectedSection"))
    }

    /**
     * What a followed address holds is never added to the portfolio: the home page with it reads as without it, its
     * value, today's move and the coins alike, and only then come «Адреса» and the address.
     */
    @Test fun aFollowedAddressChangesNothingElseOnTheHomePage() {
        val alone = texts(home())
        followAndRead()
        val root = home()
        val beside = texts(root)
        assertEquals("The page as before", alone, beside.take(alone.size))
        assertEquals("Then «Адреса»", "Адреса", beside.drop(alone.size).firstOrNull())
        assertNotNull(control(root, "Cold: "))
    }

    @Test fun anAddressNotReadYetHasNoSum() {
        repository.follow(GENESIS, "Cold")
        assertEquals("Cold: —. ещё не загружено", control(home(), "Cold: ")?.description)
    }

    @Test fun withTheAmountsHiddenTheAddressSaysNoSum() {
        followAndRead()
        val address = control(home(hidden = true), "Cold: ")
        assertEquals("Cold: ••••. обновлено ${ExchangesScreen.clock(AT)}", address?.description)
    }

    @Test fun withNoAddressThereIsNoAddressesSection() {
        val root = home()
        assertTrue("The sold coins are there", texts(root).contains("Проданные монеты"))
        assertFalse("No «Адреса»", texts(root).contains("Адреса"))
    }

    /** Until the ledger is loaded the home page has no «Адреса». */
    @Test fun whileTheLedgerLoadsThereAreNoAddresses() {
        followAndRead()
        fixture.set("purchasesLoaded", false)
        val root = home()
        assertNull(control(root, "Cold: "))
        assertFalse(texts(root).toString(), texts(root).contains("Адреса"))
    }

    /** A refresh started on «Биржи» that ends while the home page is shown has the home page drawn with its sums. */
    @Test fun aRefreshEndingOnTheHomePageDrawsItAgain() {
        repository.follow(GENESIS, "Cold")
        assertEquals("Cold: —. ещё не загружено", control(home(), "Cold: ")?.description)
        activity.pages.wallets().refresh()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RenderQueue.MERGE_MS * 2))
        idle()
        val address = control(page(), "Cold: ")
        assertEquals("Cold: \$46 240,25. обновлено ${ExchangesScreen.clock(AT)}", address?.description)
    }

    private companion object {
        const val DRAIN_MS = 500L
        const val AT = 1_765_641_600_000L
        const val BTC_USD = 92_480.5
        const val GENESIS = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        val BTC = Network.BITCOIN.coin
        val HALF = BigDecimal("0.5")
    }
}
