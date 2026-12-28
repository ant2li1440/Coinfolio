package com.coinfolio.portfolio

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Looper
import android.view.View
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.PriceChain
import com.coinfolio.portfolio.data.wallets.AddressReading
import com.coinfolio.portfolio.data.wallets.ConnectedWallet
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Holding
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.NetworkReading
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.connect.WalletSide
import com.google.firebase.FirebaseApp
import java.math.BigDecimal
import java.time.Duration
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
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
import org.robolectric.shadows.ShadowDialog

/**
 * «Биржи и кошельки» (in the settings) in the real MainActivity with the fixture's portfolio and a connected Binance,
 * the nodes and the prices replaced by fakes (a Bitcoin address holds 0.5 BTC): under its heading a search, then
 * three tabs, the exchanges, the hardware wallets and the wallet apps, of which one is shown; what is typed in the
 * search finds exchanges and wallets of all three, and the connected wallets by their addresses, at once and with the
 * cursor kept; a wallet is connected from its row, and its page and Back go the way one came; the tab and the search
 * come back with a screen created again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ConnectionsScreenTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val activity get() = controller.get()
    private val repository get() = AppContainer.of(activity).walletRepository

    /** How many times the nodes were asked for an address. */
    private var read = 0

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
        fakeNetwork()
    }

    /** The nodes answer with a reading made now: one the page does not read again for five minutes. */
    private fun fakeNetwork(
        nodes: CoroutineDispatcher = Dispatchers.Unconfined,
    ) = AppContainer.of(activity).replaceWalletNetwork(
        {
            read++
            val now = System.currentTimeMillis()
            AddressReading(now, listOf(NetworkReading.Read(Network.BITCOIN, listOf(Holding(BTC, HALF)))))
        },
        { ids ->
            val usd = mapOf("bitcoin" to BTC_USD).filterKeys { it in ids }
            PriceChain.Answer(CoinGeckoClient.MarketSnapshot(usd, emptyMap()), null)
        },
        nodes,
    )

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        AppLanguage.use(false)
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RenderQueue.MERGE_MS * 2))
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The page [section] drawn now. */
    private fun open(section: String = "exchanges"): View {
        fixture.set("selectedSection", section)
        fixture.set("selectedCoinId", null)
        fixture.invoke("render")
        idle()
        return page()
    }

    /** The page on screen now, not drawn anew. */
    private fun page() = fixture.get("pageView") as View

    /** Every text of the page, also what it has scrolled out of sight. */
    private fun texts() = UiNodes.texts(page(), whole = true).map { it.value }

    /** The tab titled [title], chosen or not; null while the search hides the tabs. */
    private fun tab(title: String) =
        UiNodes.all(page(), whole = true).firstOrNull { it.description.startsWith("Раздел: $title") }

    private fun field(): UiFields.Field = UiFields.all(page()).single()

    private fun type(value: String) {
        field().type(value)
        idle()
    }

    /** A tap on the search: it takes the cursor. */
    private fun tapSearch() {
        val search = UiNodes.all(page()).first { it.description == SEARCH }
        assertTrue("The search takes the cursor", search.focus())
        idle()
        assertTrue(field().focused)
    }

    /** The texts of [all] that are among [these], in the order the page has them. */
    private fun order(all: List<String>, vararg these: String) = all.filter { it in these }

    @Test fun underItsHeadingThePageHasASearchAndThreeTabsWithTheExchangesShown() {
        open()
        val texts = texts()
        val heading = texts.indexOf("Биржи и кошельки")
        val label = texts.indexOf("Найти биржу или кошелёк")
        assertTrue("The search is under the heading: $texts", heading in 0 until label)
        val field = field()
        assertEquals("", field.text)
        assertEquals("Имя или адрес", field.hint)
        assertEquals(SEARCH, field.description)
        assertFalse("The keyboard waits for a tap on the field", field.focused)
        val top = order(texts, "Найти биржу или кошелёк", "Биржи", "Аппаратные", "Криптокошельки", "Binance", "OKX")
        assertEquals(
            listOf("Найти биржу или кошелёк", "Биржи", "Аппаратные", "Криптокошельки", "Binance", "OKX"),
            top,
        )
        assertEquals("Раздел: Биржи, выбрано", tab("Биржи")!!.description)
        assertTrue(tab("Биржи")!!.selected)
        assertFalse(tab("Аппаратные")!!.selected)
        assertFalse(tab("Криптокошельки")!!.selected)
        assertTrue(texts.any { it.startsWith("Подключение только для чтения") })
        assertFalse("No wallet among the exchanges", texts.contains("Ledger") || texts.contains("MetaMask"))
        assertFalse("Nor what the wallets say", texts.any { it.startsWith("В стоимость портфеля") })
    }

    @Test fun aTabTappedShowsItsWalletsInPlaceOfTheExchanges() {
        open()
        val before = page()
        assertTrue(tab("Аппаратные")!!.click())
        idle()
        assertTrue(tab("Аппаратные")!!.selected)
        assertFalse(tab("Биржи")!!.selected)
        var texts = texts()
        assertEquals(listOf("Ledger", "Trezor"), order(texts, "Ledger", "Trezor", "Binance", "MetaMask"))
        assertTrue(texts.any { it.startsWith("Выберите кошелёк, чтобы подключить его") })
        assertFalse(texts.any { it.startsWith("Подключение только для чтения") })

        assertTrue(tab("Криптокошельки")!!.click())
        idle()
        texts = texts()
        assertEquals(listOf("MetaMask", "Trust Wallet"), order(texts, "MetaMask", "Trust Wallet", "Binance", "Ledger"))
        assertEquals("The page was not drawn anew for it", before, page())

        open()
        assertTrue("A page drawn again keeps its tab", tab("Криптокошельки")!!.selected)
    }

    /** «x» is in OKX, in BitBox, and in Exodus and OKX Wallet: one of each section and two of the last. */
    @Test fun whatIsTypedFindsTheExchangesAndWalletsOfEveryTabUnderTheirHeadings() {
        open()
        tapSearch()
        type("X")
        val field = field()
        assertEquals("X", field.text)
        assertTrue("The field keeps the cursor as letters are typed", field.focused)
        assertNull("The tabs give way to what is found", tab("Биржи"))
        val found = texts().dropWhile { it != "БИРЖИ" }
        val titles = listOf("БИРЖИ", "OKX", "АППАРАТНЫЕ КОШЕЛЬКИ", "BitBox", "КРИПТОКОШЕЛЬКИ", "Exodus", "OKX Wallet")
        assertEquals(titles, found.filter { it in titles || it in OTHERS })
        assertFalse("What a tab says of its own is not among them", found.any { it.startsWith("Подключение только") })
        assertNotNull(UiNodes.all(page(), whole = true).firstOrNull { it.description == "Подключить OKX" })

        type("")
        assertTrue("The tabs are back, on the one chosen before", tab("Биржи")!!.selected)
        assertTrue(texts().contains("Binance"))
    }

    @Test fun whenNothingIsFoundThePageSaysSoAndWhereToAddAWallet() {
        open()
        type("zzz")
        val texts = texts()
        val said = "Ничего не найдено. Если кошелька нет в списке, выберите «Другой кошелёк»."
        assertEquals(said, texts.last { it != "Назад" && !it.startsWith("Синхрон") })
        assertFalse(texts.contains("БИРЖИ") || texts.contains("Binance"))
    }

    /** A connected wallet is found by its address's name or text; nothing is read again for the search. */
    @Test fun aConnectedWalletIsFoundByItsAddresses() {
        repository.followed(GENESIS, "Cold", Wallet.TREZOR)
        open()
        val reads = read
        assertTrue("Read when the page is shown, whichever tab is open", reads > 0)
        for (query in listOf("col", GENESIS.takeLast(6))) {
            type(query)
            val found = texts().dropWhile { it != "АППАРАТНЫЕ КОШЕЛЬКИ" }
            assertEquals(query, listOf("АППАРАТНЫЕ КОШЕЛЬКИ", "ПОДКЛЮЧЕНЫ", "Trezor"), found.take(FOUND_HEAD))
            assertFalse("Not a kind to connect", found.contains("ПОДКЛЮЧИТЬ КОШЕЛЁК"))
            assertFalse(texts().contains("БИРЖИ") || texts().contains("КРИПТОКОШЕЛЬКИ"))
            assertTrue("With what it is worth", found.contains(Formats.money(0.5 * BTC_USD)))
        }
        assertEquals("Nothing is read for a search", reads, read)
        assertEquals("Read once", 1, reads)
    }

    /** The whole page drawn again (an address was read, an exchange connected) while one types keeps the cursor. */
    @Test fun aPageDrawnAgainKeepsWhatIsTypedAndTheCursor() {
        open()
        tapSearch()
        type("led")
        open()
        val field = field()
        assertEquals("led", field.text)
        assertTrue("The new field has the cursor", field.focused)
        assertEquals(listOf("Ledger"), order(texts(), "Ledger", "Trezor", "Binance"))
    }

    @Test fun theSearchIsEmptiedWhenThePageIsLeftAndTheTabIsKept() {
        open()
        assertTrue(tab("Аппаратные")!!.click())
        idle()
        tapSearch()
        type("led")
        open("settings")
        open()
        val field = field()
        assertEquals("", field.text)
        assertFalse("No keyboard over a page just opened", field.focused)
        assertTrue(tab("Аппаратные")!!.selected)
    }

    /** The control described as [said]; what is under a page's fold is there too. */
    private fun tap(said: String) {
        val control = UiNodes.all(page(), whole = true).first { it.description == said }
        assertTrue(said, control.click())
        idle()
    }

    private fun section() = fixture.get("selectedSection")

    private fun back() {
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
    }

    /**
     * A wallet is connected from its row: the page that connects it, its form, the wallet's own page with what it
     * holds. Back then goes to «Биржи и кошельки» on the tab it was opened from, where the wallet is among the
     * connected ones, and from there home.
     */
    @Test fun aWalletIsConnectedFromItsRowAndBackGoesTheWayOneCame() {
        open()
        assertTrue(tab("Аппаратные")!!.click())
        idle()
        tap("Ledger: Подключить. По публичному адресу")
        assertEquals("connect/ledger", section())
        assertTrue(texts().containsAll(listOf("Подключить кошелёк", "Ledger", "Добавить адрес вручную")))

        tap("Добавить адрес вручную")
        val form = ShadowDialog.getLatestDialog()
        UiFields.all(form.window!!.decorView)[0].type(GENESIS)
        assertTrue(UiDialogs.positive(form).press())
        idle()
        assertFalse(form.isShowing)
        assertEquals("wallet/1", section())
        assertTrue(texts().toString(), texts().containsAll(listOf("ПОДКЛЮЧЁН · ТОЛЬКО ЧТЕНИЕ", "BTC", GENESIS)))
        assertEquals(1, read)

        back()
        assertEquals("exchanges", section())
        assertTrue(tab("Аппаратные")!!.selected)
        assertEquals(listOf("ПОДКЛЮЧЕНЫ", "Ledger", "ПОДКЛЮЧИТЬ КОШЕЛЁК", "Ledger", "Trezor"),
            order(texts(), "ПОДКЛЮЧЕНЫ", "ПОДКЛЮЧИТЬ КОШЕЛЁК", "Ledger", "Trezor"))
        back()
        assertEquals("portfolio", section())
    }

    /** Phantom leads back to the app with its answer: the wallet's page takes the place of the one that connects it. */
    @Test fun aLinkBackFromAWalletsAppOpensTheWallet() {
        open("connect/phantom")
        tap("Подключить Phantom")
        val asked = shadowOf(activity).nextStartedActivity.dataString!!
        val link = Uri.parse("coinfolio://wallet/phantom").buildUpon()
        WalletSide.phantom(asked, SOLANA).forEach { (name, value) -> link.appendQueryParameter(name, value) }
        val back = Intent(Intent.ACTION_VIEW, link.build()).addCategory(Intent.CATEGORY_BROWSABLE)
        val app = activity.packageManager.resolveActivity(Intent(back), PackageManager.MATCH_DEFAULT_ONLY)
        assertEquals(MainActivity::class.java.name, app?.activityInfo?.name)

        controller.pause().newIntent(back).resume()
        idle()
        assertEquals("wallet/1", section())
        assertTrue(texts().toString(), texts().containsAll(listOf("Phantom", SOLANA)))
        back()
        assertEquals("portfolio", section())
    }

    /** What the nodes answer while a wallet's page is shown is on the page at once. */
    @Test fun aWalletsPageIsDrawnAgainOnceItsAddressesAreRead() {
        val nodes = StandardTestDispatcher()
        fakeNetwork(nodes)
        repository.followed(GENESIS, "Cold", Wallet.TREZOR)
        open("wallet/1")
        assertTrue(texts().toString(), texts().contains("Загружаем балансы…"))
        repeat(ROUNDS) {
            nodes.scheduler.advanceUntilIdle()
            idle()
        }
        assertFalse(texts().toString(), texts().contains("Загружаем балансы…"))
        assertTrue(texts().toString(), texts().contains(Formats.money(BTC_USD / 2)))
    }

    /** Disconnected on its page, the wallet leaves it for the page it was opened from. */
    @Test fun aWalletDisconnectedLeavesItsPage() {
        repository.followed(GENESIS, "Cold", Wallet.TREZOR)
        open()
        assertTrue(tab("Аппаратные")!!.click())
        idle()
        tap(UiNodes.all(page(), whole = true).first { it.description.startsWith("Trezor: \$") }.description)
        assertEquals("wallet/1", section())
        tap("Отключить Trezor")
        assertTrue(UiDialogs.positive(ShadowDialog.getLatestDialog()).press())
        idle()
        assertEquals("exchanges", section())
        assertFalse(texts().contains("ПОДКЛЮЧЕНЫ"))
        assertEquals(emptyList<FollowedAddress>(), repository.state.value.addresses)
    }

    /** An address moved to another wallet: that wallet's page takes the place of the one it left. */
    @Test fun anAddressMovedOpensThePageOfItsNewWallet() {
        repository.followed(GENESIS, "Cold", Wallet.TREZOR)
        open()
        open("wallet/1")
        tap("Перенести «Cold» в другой кошелёк")
        val ask = ShadowDialog.getLatestDialog()
        assertTrue(UiDialogs.choose(ask, UiDialogs.items(ask).indexOf("Новый: MetaMask")))
        idle()
        assertEquals("wallet/2", section())
        assertEquals(listOf(ConnectedWallet("2", Wallet.METAMASK)), repository.state.value.wallets)
        assertTrue("Its heading too", texts().count { it == "MetaMask" } >= 2)
    }

    /** The page of a wallet connected no more, as one signed out leaves it, is empty and still goes back. */
    @Test fun thePageOfAWalletConnectedNoMoreIsEmpty() {
        open("wallet/7")
        assertTrue(texts().toString(), texts().contains("Биржи и кошельки"))
        assertFalse(texts().contains("ПОДКЛЮЧЁН · ТОЛЬКО ЧТЕНИЕ"))
        back()
        assertEquals("portfolio", section())
    }

    /** Turned, or brought back by the system: the new screen has the tab and the search of the old one. */
    @Test fun theTabAndTheSearchComeBackWithTheScreen() {
        open()
        assertTrue(tab("Криптокошельки")!!.click())
        idle()
        type("meta")
        val old = activity

        controller.recreate()
        fixture.activity = controller.get()
        fixture.seed()
        fakeNetwork()

        assertNotSame(old, activity)
        assertEquals(2, activity.pages.connectionsMemory().tab)
        assertEquals("meta", activity.pages.connectionsMemory().query)
        open()
        assertEquals("meta", field().text)
        assertEquals(listOf("MetaMask"), order(texts(), "MetaMask", "Trust Wallet", "Binance"))
        type("")
        assertTrue(tab("Криптокошельки")!!.selected)
    }

    @Test fun aTabThatDoesNotExistIsRestoredAsTheFirst() {
        val memory = ConnectionsMemory()
        memory.restore(LAST_TAB, "x")
        assertEquals(LAST_TAB to "x", memory.tab to memory.query)
        memory.restore(LAST_TAB + 1, null)
        assertEquals(0 to "", memory.tab to memory.query)
        memory.restore(-1, "")
        assertEquals(0, memory.tab)
    }

    private companion object {
        const val DRAIN_MS = 500L

        /** How many times the nodes and the page take turns until both are done. */
        const val ROUNDS = 3
        const val SEARCH = "Поиск биржи или кошелька по названию или адресу"
        const val BTC_USD = 92_480.5
        const val GENESIS = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        const val SOLANA = "7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU"
        const val LAST_TAB = 2

        /** The heading of the section, that of the connected wallets, and the first of them. */
        const val FOUND_HEAD = 3
        val BTC = Network.BITCOIN.coin
        val HALF = BigDecimal("0.5")

        /** Exchanges and wallets without an «x» in their names: none of them is found by it. */
        val OTHERS = listOf("Binance", "Bybit", "Ledger", "Trezor", "MetaMask", "Trust Wallet", "Phantom")
    }
}
