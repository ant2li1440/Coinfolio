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
 * search finds exchanges and wallets of all three, and the addresses of the wallets, at once and with the cursor
 * kept; an address's row on the home page opens the tab of its wallet; the tab and the search come back with a
 * screen created again.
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
    private fun fakeNetwork() = AppContainer.of(activity).replaceWalletNetwork(
        {
            read++
            val now = System.currentTimeMillis()
            AddressReading(now, listOf(NetworkReading.Read(Network.BITCOIN, listOf(Holding(BTC, HALF)))))
        },
        { ids ->
            val usd = mapOf("bitcoin" to BTC_USD).filterKeys { it in ids }
            PriceChain.Answer(CoinGeckoClient.MarketSnapshot(usd, emptyMap()), null)
        },
        Dispatchers.Unconfined,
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
        assertFalse("Nor what the addresses say", texts.any { it.startsWith("Балансы адресов") })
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
        assertTrue(texts.any { it.startsWith("Аппаратный кошелёк добавляется публичным адресом") })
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
        val said = "Ничего не найдено. Если кошелька нет в списке, добавьте его адрес в «Другой кошелёк»."
        assertEquals(said, texts.last { it != "Назад" && !it.startsWith("Синхрон") })
        assertFalse(texts.contains("БИРЖИ") || texts.contains("Binance"))
    }

    /** An address is found by its name or its text, under its wallet; nothing is read again for the search. */
    @Test fun anAddressIsFoundByItsNameOrItsTextUnderItsWallet() {
        repository.follow(GENESIS, "Cold", Wallet.TREZOR)
        open()
        val reads = read
        assertTrue("Read when the page is shown, whichever tab is open", reads > 0)
        type("col")
        val byName = texts().dropWhile { it != "АППАРАТНЫЕ КОШЕЛЬКИ" }
        assertEquals(listOf("АППАРАТНЫЕ КОШЕЛЬКИ", "Trezor", "1 АДРЕС", "Cold"), byName.take(FOUND_HEAD))
        assertFalse(texts().contains("БИРЖИ") || texts().contains("КРИПТОКОШЕЛЬКИ"))
        assertTrue("With what it is worth", byName.contains(Formats.money(0.5 * BTC_USD)))

        type(GENESIS.takeLast(6))
        assertEquals(listOf("АППАРАТНЫЕ КОШЕЛЬКИ", "Trezor"), texts().dropWhile { it != "АППАРАТНЫЕ КОШЕЛЬКИ" }.take(2))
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

    /**
     * An address marked as another wallet's among what the search found stays found, under its new wallet; the tab
     * of that wallet is the one shown once the search is emptied.
     */
    @Test fun anAddressMarkedAmongWhatWasFoundStaysFoundUnderItsNewWallet() {
        repository.follow(GENESIS, "Cold", Wallet.TREZOR)
        open()
        type("cold")
        val move = UiNodes.all(page(), whole = true).first { it.description == "Перенести «Cold» в другой кошелёк" }
        assertTrue(move.click())
        idle()
        val ask = ShadowDialog.getLatestDialog()
        assertEquals("Trezor", UiDialogs.items(ask)[UiDialogs.chosen(ask)])
        assertTrue(UiDialogs.choose(ask, UiDialogs.items(ask).indexOf("MetaMask")))
        idle()
        assertEquals("cold", field().text)
        val found = texts().dropWhile { it != "КРИПТОКОШЕЛЬКИ" }
        assertEquals(listOf("КРИПТОКОШЕЛЬКИ", "MetaMask", "1 АДРЕС", "Cold"), found.take(FOUND_HEAD))
        assertFalse(texts().contains("АППАРАТНЫЕ КОШЕЛЬКИ"))
        type("")
        assertTrue(tab("Криптокошельки")!!.selected)
    }

    /** A row of «Адреса» on the home page opens the page on the tab of the address's wallet, the search empty. */
    @Test fun anAddressesRowOfTheHomePageOpensTheTabOfItsWallet() {
        repository.follow(GENESIS, "Cold", Wallet.TREZOR)
        open()
        type("okx")
        val home = open("portfolio")
        val row = UiNodes.all(home, whole = true).first { it.description.startsWith("Cold: ") }
        assertTrue(row.click())
        idle()
        assertEquals("exchanges", fixture.get("selectedSection"))
        assertEquals("", field().text)
        assertTrue(tab("Аппаратные")!!.selected)
        val texts = texts()
        val place = texts.indexOf("Cold")
        assertTrue(texts.toString(), place in (texts.indexOf("Trezor") + 1) until texts.indexOf("Tangem"))
    }

    /** An address marked as a wallet of the other tab is shown there: the page goes to that tab. */
    @Test fun anAddressMarkedAsAWalletOfAnotherTabTakesThePageThere() {
        repository.follow(GENESIS, "Cold")
        open()
        assertTrue(tab("Криптокошельки")!!.click())
        idle()
        val move = UiNodes.all(page(), whole = true).first { it.description == "Перенести «Cold» в другой кошелёк" }
        assertTrue(move.click())
        idle()
        val ask = ShadowDialog.getLatestDialog()
        assertTrue(UiDialogs.choose(ask, UiDialogs.items(ask).indexOf("Ledger")))
        idle()
        assertEquals(listOf(Wallet.LEDGER), repository.state.value.addresses.map { it.wallet })
        assertTrue(tab("Аппаратные")!!.selected)
        val texts = texts()
        val place = texts.indexOf("Cold")
        assertTrue(texts.toString(), place in (texts.indexOf("Ledger") + 1) until texts.indexOf("Trezor"))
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
        const val SEARCH = "Поиск биржи или кошелька по названию или адресу"
        const val BTC_USD = 92_480.5
        const val GENESIS = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        const val LAST_TAB = 2

        /** A section's heading, a wallet's title and state, and the name of its first address. */
        const val FOUND_HEAD = 4
        val BTC = Network.BITCOIN.coin
        val HALF = BigDecimal("0.5")

        /** Exchanges and wallets without an «x» in their names: none of them is found by it. */
        val OTHERS = listOf("Binance", "Bybit", "Ledger", "Trezor", "MetaMask", "Trust Wallet", "Phantom")
    }
}
