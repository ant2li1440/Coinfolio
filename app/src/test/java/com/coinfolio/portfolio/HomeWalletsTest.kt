package com.coinfolio.portfolio

import android.os.Looper
import android.view.View
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.CloudRepository
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.LedgerState
import com.coinfolio.portfolio.data.PriceChain
import com.coinfolio.portfolio.data.wallets.AddressReading
import com.coinfolio.portfolio.data.wallets.Coin
import com.coinfolio.portfolio.data.wallets.Holding
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.NetworkReading
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletPlace
import com.coinfolio.portfolio.data.wallets.count
import com.coinfolio.portfolio.data.wallets.leave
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
 * as without it until the wallet is added to the portfolio: then its coins are in the value and in «Активы», each once,
 * as an exchange's. Until the ledger is loaded there is none. A refresh that ends while the home page is shown draws
 * it again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HomeWalletsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val activity get() = controller.get()
    private val repository get() = AppContainer.of(activity).walletRepository

    /** How many times the address was read, and what it holds half of. */
    private var reads = 0
    private var held = BTC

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
            {
                reads++
                AddressReading(AT, listOf(NetworkReading.Read(Network.BITCOIN, listOf(Holding(held, HALF)))))
            },
            { ids ->
                val usd = mapOf("bitcoin" to BTC_USD, "ondo-finance" to 1.5).filterKeys { it in ids }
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

    /** What the page of [coin], drawn now, shows. */
    private fun coin(coin: String): List<String> {
        fixture.set("selectedSection", "portfolio")
        fixture.set("selectedCoinId", coin)
        fixture.invoke("render")
        idle()
        return texts(page())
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
        assertEquals("Ledger: \$46 240,25. обновлено ${ExchangesScreen.clock(AT)} · не в портфеле", wallet?.description)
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
     * What a wallet not added to the portfolio holds is no part of it: the home page with it reads as without it, its
     * value, today's move and the coins alike, and only then come «Кошельки» and the wallet.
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

    /** Added to the open portfolio, the wallet is in its value and in the rows of its coins; its cost is not known. */
    @Test fun aWalletAddedToThePortfolioIsInItsValueAndAmongItsAssets() {
        followAndRead()
        val before = texts(home())
        assertTrue(before.toString(), before.contains(Formats.money(COINS)))
        repository.change { it.count("1", WalletPlace(null)) }
        val root = home()
        val texts = texts(root)
        assertTrue(texts.toString(), texts.contains(Formats.money(COINS + WORTH)))
        val note = "В стоимости — ${Formats.money(WORTH)} в кошельках. Цена покупки этих монет неизвестна, поэтому"
        assertTrue(texts.toString(), texts.any { it.startsWith(note) })
        val said = control(root, "Ledger: ")!!.description
        assertTrue("Nothing more to say of it: $said", said.endsWith("обновлено ${ExchangesScreen.clock(AT)}"))
        fun figures(shown: List<String>) = shown.dropWhile { it.uppercase() != "ИНВЕСТИРОВАНО" }.take(FIGURES)
        assertEquals(FIGURES, figures(before).size)
        assertEquals("What was paid and the result stay", figures(before), figures(texts))

        repository.change { it.leave("1", "BITCOIN:", true) }
        assertTrue("A coin left out is not counted", texts(home()).contains(Formats.money(COINS)))
        repository.change {
            it.leave("1", "BITCOIN:", false)
            it.count("1", WalletPlace("b1"))
        }
        assertTrue("Nor a wallet of another portfolio", texts(home()).contains(Formats.money(COINS)))
    }

    /** «Аналитика» → «Состав» says what part of the portfolio the wallet holds. */
    @Test fun theAnalyticsSayWhatTheWalletHolds() {
        followAndRead()
        repository.change { it.count("1", WalletPlace(null)) }
        fixture.set("selectedSection", "analytics")
        fixture.invoke("render")
        idle()
        assertTrue(control(page(), "Состав")!!.click())
        idle()
        val said = UiNodes.descriptions(page())
        val part = Formats.percent(WORTH / (COINS + WORTH) * 100)
        assertTrue(said.toString(), said.contains("Ledger: ${Formats.money(WORTH)}, $part"))
    }

    /** The coin's page lists the wallet as it lists an exchange; a tap opens the wallet's page. */
    @Test fun theCoinsPageListsTheWalletThatHoldsIt() {
        followAndRead()
        repository.change { it.count("1", WalletPlace(null)) }
        val shown = coin("bitcoin")
        assertTrue(shown.toString(), shown.contains("В кошельках"))
        val note = shown.single { it.contains("Цена покупки монет в кошельках неизвестна") }
        val twice = "Если в кошельках лежат те же монеты, что записаны покупками, в стоимости портфеля они " +
            "посчитаны дважды."
        assertTrue(note, note.endsWith(twice))
        val row = "Ledger: ${Formats.quantity(0.5)} BTC, ${Formats.money(WORTH)}. Открыть кошелёк"
        val ledger = control(page(), "Ledger: ")!!
        assertEquals(row, ledger.description)
        assertTrue(ledger.click())
        idle()
        assertEquals("wallet/1", fixture.get("selectedSection"))
        assertNull(fixture.get("selectedCoinId"))
    }

    /** A counted wallet never read is read when the home page is shown; one not counted is not. */
    @Test fun aCountedWalletIsReadAgainWhenTheHomePageIsShown() {
        follow()
        home()
        assertEquals(0, reads)
        repository.change { it.count("1", WalletPlace(null)) }
        home()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RenderQueue.MERGE_MS * 2))
        idle()
        assertTrue("It was read", reads > 0)
        assertTrue(texts(page()).toString(), texts(page()).contains(Formats.money(COINS + WORTH)))
    }

    /** A coin the app does not list, held by the wallet alone, is called by its ticker. */
    @Test fun aCoinOnlyTheWalletHoldsIsCalledByItsTicker() {
        held = Coin("ONDO", "ondo-finance", 18)
        followAndRead()
        repository.change { it.count("1", WalletPlace(null)) }
        val rows = UiNodes.all(home()).map { it.description }
        assertTrue(rows.toString(), rows.any { it.contains("ONDO на Ledger") })
        val shown = coin("ondo-finance")
        assertTrue(shown.toString(), shown.contains("ONDO"))
        assertFalse(shown.toString(), shown.any { it.contains("ONDO-FINANCE") })
    }

    /** Coins are held on exchanges, in wallets or on both, and the notes say where. */
    @Test fun whereCoinsAreHeldIsSaidByWhoHoldsThem() {
        fun where(vararg holders: String) = Holders.where(activity, holders.toList())
        assertEquals("на биржах", where("binance", "okx"))
        assertEquals("в кошельках", where("wallet/1"))
        assertEquals("на биржах и в кошельках", where("binance", "wallet/1"))
    }

    /** What the wallets' pages know of the account's portfolios: not the archived ones, nor the coins sold out. */
    @Test fun theOpenPortfolioIsThatOfTheAccount() {
        val portfolio = AccountPortfolio(activity)
        activity.account.books.clear()
        activity.account.books += CloudRepository.Book("trade", "Трейдинг")
        activity.account.books += CloudRepository.Book("old", "Старый", true)
        assertEquals(listOf("trade"), portfolio.others())
        assertEquals("Трейдинг", portfolio.name("trade"))
        val recorded = portfolio.recorded()
        assertTrue(recorded.toString(), "bitcoin" in recorded)
        assertFalse("Dogecoin is sold out: $recorded", "dogecoin" in recorded)
    }

    /** The server says which portfolios there are: a wallet of one deleted since is counted in none. */
    @Test fun aWalletOfAPortfolioDeletedSinceIsCountedInNone() {
        follow()
        fun known(vararg ids: String) {
            val books = ids.map { CloudRepository.Book(it, it) }
            val now = LedgerState("uid", null, books = books, booksFromCache = false)
            activity.services.sync().apply(LedgerState("uid", null), now)
        }
        repository.change { it.count("1", WalletPlace("trade")) }
        known("trade", "other")
        assertEquals(WalletPlace("trade"), repository.state.value.wallets.single().place)
        known("other")
        assertNull(repository.state.value.wallets.single().place)
    }

    @Test fun aWalletNotReadYetHasNoSum() {
        follow()
        assertEquals("Ledger: —. ещё не загружено · не в портфеле", control(home(), "Ledger: ")?.description)
    }

    @Test fun withTheAmountsHiddenTheWalletSaysNoSum() {
        followAndRead()
        val wallet = control(home(hidden = true), "Ledger: ")
        assertEquals("Ledger: ••••. обновлено ${ExchangesScreen.clock(AT)} · не в портфеле", wallet?.description)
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
        assertEquals("Ledger: —. ещё не загружено · не в портфеле", control(home(), "Ledger: ")?.description)
        activity.pages.wallets().refresh()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RenderQueue.MERGE_MS * 2))
        idle()
        val wallet = control(page(), "Ledger: ")
        assertEquals("Ledger: \$46 240,25. обновлено ${ExchangesScreen.clock(AT)} · не в портфеле", wallet?.description)
    }

    private companion object {
        const val DRAIN_MS = 500L
        const val AT = 1_765_641_600_000L
        const val BTC_USD = 92_480.5

        /** What the fixture's own coins are worth, and the wallet's; the three figures and their titles. */
        const val COINS = 57_146.64
        const val WORTH = 46_240.25
        const val FIGURES = 6
        const val GENESIS = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        val BTC = Network.BITCOIN.coin
        val HALF = BigDecimal("0.5")
    }
}
