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
import com.coinfolio.portfolio.data.wallets.Wallet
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
 * «Кошельки» on the home page, in the real MainActivity with the fixture's portfolio and a connected Binance, the nodes
 * and the prices replaced by fakes (a Bitcoin address holds 0.5 BTC): under the coins each connected wallet has a row
 * with what it was worth when last read, which opens the wallet's page; the rest of the home page, its value first, is
 * as without it. Until the ledger is loaded there is none. A refresh that ends while the home page is shown draws it
 * again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HomeWalletsTest {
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

    /** Follows the Bitcoin address as one of a new Ledger. */
    private fun follow() = repository.followed(GENESIS, "Cold", Wallet.LEDGER)

    private fun followAndRead() {
        follow()
        runBlocking { repository.refresh() }
    }

    @Test fun aConnectedWalletIsShownUnderTheCoinsAndOpensItsPage() {
        followAndRead()
        val root = home()
        val texts = texts(root)
        assertTrue(texts.toString(), texts.indexOf("Кошельки") > texts.indexOf("Проданные монеты"))
        val wallet = control(root, "Ledger: ")
        assertEquals("Ledger: \$46 240,25. обновлено ${ExchangesScreen.clock(AT)}", wallet?.description)
        assertTrue(wallet!!.click())
        idle()
        assertEquals("wallet/1", fixture.get("selectedSection"))
        val shown = UiNodes.texts(page(), whole = true).map { it.value }
        assertTrue(shown.toString(), shown.containsAll(listOf("Ledger", "ПОДКЛЮЧЁН · ТОЛЬКО ЧТЕНИЕ", "Cold", GENESIS)))
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
        assertEquals("Back goes where it was opened from", "portfolio", fixture.get("selectedSection"))
    }

    /**
     * What a wallet holds is never added to the portfolio: the home page with it reads as without it, its value,
     * today's move and the coins alike, and only then come «Кошельки» and the wallet.
     */
    @Test fun aConnectedWalletChangesNothingElseOnTheHomePage() {
        val alone = texts(home())
        followAndRead()
        val root = home()
        val beside = texts(root)
        assertEquals("The page as before", alone, beside.take(alone.size))
        assertEquals("Then «Кошельки»", "Кошельки", beside.drop(alone.size).firstOrNull())
        assertNotNull(control(root, "Ledger: "))
    }

    @Test fun aWalletNotReadYetHasNoSum() {
        follow()
        assertEquals("Ledger: —. ещё не загружено", control(home(), "Ledger: ")?.description)
    }

    @Test fun withTheAmountsHiddenTheWalletSaysNoSum() {
        followAndRead()
        val wallet = control(home(hidden = true), "Ledger: ")
        assertEquals("Ledger: ••••. обновлено ${ExchangesScreen.clock(AT)}", wallet?.description)
    }

    @Test fun withNoWalletThereIsNoWalletsSection() {
        val root = home()
        assertTrue("The sold coins are there", texts(root).contains("Проданные монеты"))
        assertFalse("No «Кошельки»", texts(root).contains("Кошельки"))
    }

    /** Until the ledger is loaded the home page has no «Кошельки». */
    @Test fun whileTheLedgerLoadsThereAreNoWallets() {
        followAndRead()
        fixture.set("purchasesLoaded", false)
        val root = home()
        assertNull(control(root, "Ledger: "))
        assertFalse(texts(root).toString(), texts(root).contains("Кошельки"))
    }

    /** A refresh started on «Биржи» that ends while the home page is shown has the home page drawn with its sums. */
    @Test fun aRefreshEndingOnTheHomePageDrawsItAgain() {
        follow()
        assertEquals("Ledger: —. ещё не загружено", control(home(), "Ledger: ")?.description)
        activity.pages.wallets().refresh()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RenderQueue.MERGE_MS * 2))
        idle()
        val wallet = control(page(), "Ledger: ")
        assertEquals("Ledger: \$46 240,25. обновлено ${ExchangesScreen.clock(AT)}", wallet?.description)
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
