package com.coinfolio.portfolio

import android.content.Context
import android.os.Looper
import android.view.View
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.CloudRepository
import com.coinfolio.portfolio.data.ExchangeGateway
import com.coinfolio.portfolio.data.ExchangeKeys
import com.coinfolio.portfolio.data.ExchangeRepository
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel
import com.google.firebase.FirebaseApp
import java.time.Duration
import kotlinx.coroutines.test.StandardTestDispatcher
import org.json.JSONArray
import org.json.JSONObject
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
 * The two lists of the home page and the tabs that choose between them, in the real MainActivity with the fixture's
 * portfolio and a connected Binance. «Активы» is chosen at first: the coins with their search and sort, and no
 * exchange among them or under them. A tap on «Биржи» shows the connected exchanges in place of the coins: each opens
 * the page of that exchange alone, and back from it returns to the exchanges; under them is the way to where
 * exchanges are connected. With none connected the list says so and offers to connect one. The search leaves with
 * the coins and comes back with them, and a long portfolio's page stays where it was when the lists change.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HomeTabsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
    }

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        AppLanguage.use(false)
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The home page, drawn anew, with the amounts [hidden] or shown. */
    private fun home(hidden: Boolean = false): View {
        fixture.set("balancesHidden", hidden)
        fixture.set("selectedSection", "portfolio")
        fixture.set("selectedCoinId", null)
        fixture.invoke("render")
        idle()
        return page()
    }

    /** The page drawn now. */
    private fun page() = fixture.get("pageView") as View

    private fun texts(root: View) = UiNodes.texts(root).map { it.value }

    /** The control described as starting with [start], or null. */
    private fun control(root: View, start: String) = UiNodes.all(root).firstOrNull { it.description.startsWith(start) }

    /** The coins listed, as a screen reader says each row. */
    private fun coins(root: View) = UiNodes.all(root).map { it.description }.filter { it.startsWith("Позиция ") }

    /** Taps the tab or button said [name] on the page drawn now, and returns the page drawn after it. */
    private fun tap(name: String): View {
        val control = UiNodes.find(page(), name)
        assertNotNull("«$name» is on the page", control)
        assertTrue("«$name» took the tap", control!!.click())
        idle()
        return page()
    }

    private fun model() = fixture.invoke("portfolioModel") as PortfolioViewModel

    @Test fun theCoinsAreShownFirstWithNoExchangeAmongThem() {
        val root = home()
        assertTrue("«Активы» is chosen", UiNodes.find(root, "Активы")!!.selected)
        assertFalse("«Биржи» is not", UiNodes.find(root, "Биржи")!!.selected)
        assertEquals(COINS, coins(root).size)
        assertNotNull(UiNodes.find(root, SEARCH))
        assertNotNull(UiNodes.find(root, SORT))
        assertTrue("The sold coins are under the coins", texts(root).contains("Проданные монеты"))
        assertNull("No exchange among the coins or under them", control(root, "Binance: "))
        assertNull(UiNodes.find(root, SETTINGS))
    }

    @Test fun theExchangesTakeThePlaceOfTheCoins() {
        home()
        val root = tap("Биржи")
        assertTrue("«Биржи» is chosen", UiNodes.find(root, "Биржи")!!.selected)
        assertFalse("«Активы» is not", UiNodes.find(root, "Активы")!!.selected)
        val binance = control(root, "Binance: ")!!
        assertTrue(binance.description, binance.description.startsWith("Binance: \$"))
        assertEquals("No coin", emptyList<String>(), coins(root))
        assertNull("The search is the coins'", UiNodes.find(root, SEARCH))
        assertNull("The sort is the coins'", UiNodes.find(root, SORT))
        assertFalse("The sold coins are under the coins", texts(root).contains("Проданные монеты"))
        assertNotNull("The way to where exchanges are connected", UiNodes.find(root, SETTINGS))
        assertFalse("One is connected", texts(root).any { it.startsWith("Биржи не подключены") })

        val back = tap("Активы")
        assertTrue(UiNodes.find(back, "Активы")!!.selected)
        assertEquals("The coins again", COINS, coins(back).size)
        assertNull(control(back, "Binance: "))
    }

    /** The top of the page (its value) is the same under either list: the tabs change only what is under them. */
    @Test fun theTopOfThePageIsTheSameUnderEitherList() {
        val coins = texts(home())
        val exchanges = texts(tap("Биржи"))
        val top = coins.takeWhile { it != "Активы" }
        assertTrue("The page has a top: $coins", top.isNotEmpty())
        assertEquals(top, exchanges.takeWhile { it != "Активы" })
    }

    @Test fun anExchangeOpensItsPageAndBackReturnsToTheExchanges() {
        home()
        tap("Биржи")
        assertTrue(control(page(), "Binance: ")!!.click())
        idle()
        assertEquals("The page of that exchange alone", "exchange/binance", fixture.get("selectedSection"))
        val root = tap("Назад")
        assertEquals("portfolio", fixture.get("selectedSection"))
        assertTrue("Back where it was opened from", UiNodes.find(root, "Биржи")!!.selected)
        assertNotNull(control(root, "Binance: "))
    }

    /**
     * Every connected exchange is listed, whatever portfolio counts it: one counted in another portfolio says so
     * under its total (the fixture's is), and one counted in the open portfolio says nothing more.
     */
    @Test fun anExchangeCountedInAnotherPortfolioSaysSo() {
        home()
        val total = "Binance: " + Formats.money(BINANCE_TOTAL) + ". обновлено "
        val other = control(tap("Биржи"), "Binance: ")!!.description
        assertTrue(other, other.startsWith(total))
        assertTrue("A portfolio the account does not know by name: $other", other.endsWith(". другой портфель"))
        assertTrue(texts(page()).contains("другой портфель"))

        Exchanges.setBook(RuntimeEnvironment.getApplication(), Exchanges.BINANCE, null)
        home()
        val here = control(page(), "Binance: ")!!.description
        assertTrue("Counted in the open portfolio: $here", here.startsWith(total))
        assertFalse(here, here.contains("портфель"))
        assertFalse(texts(page()).any { it.contains("портфель «") || it == "другой портфель" })

        @Suppress("UNCHECKED_CAST")
        (fixture.get("books") as MutableList<CloudRepository.Book>) += CloudRepository.Book("b1", "Долгосрок")
        Exchanges.setBook(RuntimeEnvironment.getApplication(), Exchanges.BINANCE, "b1")
        home()
        val named = control(page(), "Binance: ")!!.description
        assertTrue(named, named.endsWith(". портфель «Долгосрок»"))
        assertTrue(texts(page()).contains("портфель «Долгосрок»"))
    }

    @Test fun theButtonUnderTheExchangesOpensWhereTheyAreConnected() {
        home()
        tap("Биржи")
        tap(SETTINGS)
        assertEquals("exchanges", fixture.get("selectedSection"))
    }

    @Test fun withNoExchangeConnectedTheListSaysSoAndOffersToConnectOne() {
        ExchangeKeys.delete(RuntimeEnvironment.getApplication(), "binance")
        home()
        val root = tap("Биржи")
        assertNull("No exchange row", control(root, "Binance: "))
        assertTrue(texts(root).toString(), texts(root).any { it.startsWith("Биржи не подключены") })
        assertNull(UiNodes.find(root, SETTINGS))
        tap("Подключить биржу")
        assertEquals("exchanges", fixture.get("selectedSection"))
    }

    @Test fun withTheAmountsHiddenNoSumIsSaid() {
        home(hidden = true)
        val exchange = control(tap("Биржи"), "Binance: ")!!
        assertFalse(exchange.description, exchange.description.contains("$"))
        assertTrue(exchange.description.startsWith("Binance: ••••. "))
    }

    /** Keeps the balances of Binance as read at [at]: [coins] coins worth a hundred dollars each. */
    private fun keep(at: Long, coins: Double) {
        val held = JSONObject().put("asset", "BTC").put("quantity", coins).put("price", HUNDRED)
        val read = JSONObject().put("at", at).put("balances", JSONArray().put(held))
        RuntimeEnvironment.getApplication().getSharedPreferences("coinfolio_exchanges_v1", Context.MODE_PRIVATE)
            .edit().putString("snapshot/binance", read.toString()).commit()
    }

    /** An exchange that answers when the test lets it, and keeps what it read as the real one does. */
    private inner class Gateway : ExchangeGateway {
        val asked = mutableListOf<String>()

        override fun connect(context: Context, exchange: String, credentials: Exchanges.Credentials) = Unit

        override fun refresh(context: Context, exchange: String) {
            asked += exchange
            keep(System.currentTimeMillis(), 2.0)
        }
    }

    /**
     * Balances read long ago are read anew as the list of the exchanges is shown, and not while the coins are; the
     * list is drawn again with the answer, which is not asked for again.
     */
    @Test fun showingTheExchangesReadsOldBalancesAnew() {
        val gateway = Gateway()
        val exchange = StandardTestDispatcher()
        AppContainer.of(fixture.activity).replaceExchanges(ExchangeRepository(fixture.activity, gateway, exchange))

        /** The exchange answers what it was asked so far, and the page asked to be drawn is drawn. */
        fun answer() {
            exchange.scheduler.runCurrent()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RenderQueue.MERGE_MS * 2))
            idle()
        }
        keep(LONG_AGO, 1.0)
        home()
        answer()
        assertEquals("Not while the coins are shown", emptyList<String>(), gateway.asked)

        val old = control(tap("Биржи"), "Binance: ")!!.description
        assertTrue("What was read long ago, until the answer: $old", old.startsWith("Binance: \$100,00. "))
        answer()
        assertEquals(listOf("binance"), gateway.asked)
        val fresh = control(page(), "Binance: ")!!.description
        assertTrue("Drawn again with the answer: $fresh", fresh.startsWith("Binance: \$200,00. "))
        answer()
        assertEquals("Fresh balances are not read again", listOf("binance"), gateway.asked)
    }

    @Test fun theSearchLeavesWithTheCoinsAndComesBackWithThem() {
        home()
        tap(SEARCH)
        UiFields.all(page()).single().type("eth")
        idle()
        assertEquals(1, coins(page()).size)
        assertEquals("No field over the exchanges", emptyList<UiFields.Field>(), UiFields.all(tap("Биржи")))
        val back = tap("Активы")
        assertEquals("The field is back with what was typed", "eth", UiFields.all(back).single().text)
        assertEquals(1, coins(back).size)
    }

    @Test fun theTabsAreSaidInEnglish() {
        AppLanguage.use(true)
        val root = home()
        assertTrue(UiNodes.find(root, "Assets")!!.selected)
        val exchanges = tap("Exchanges")
        assertTrue(UiNodes.find(exchanges, "Exchanges")!!.selected)
        assertNotNull(UiNodes.find(exchanges, "Exchange settings"))
    }

    /**
     * A long portfolio's coins are a list with the page's parts as its first item; the exchanges are one page. The
     * page stays where it was when one takes the other's place, so the tabs stay under the finger.
     */
    @Test fun aLongPortfolioStaysWhereItWasWhenTheListsChange() {
        @Suppress("UNCHECKED_CAST")
        val buys = fixture.get("purchases") as MutableList<Portfolio.Purchase>
        for ((i, coin) in MORE.withIndex()) buys += Portfolio.Purchase("m$i", coin, 1.0, 10.0, "2026-01-05", 10.0)
        home()
        val list = fixture.get("rowsList") as RowsList
        list.scrollBy(DOWN_PX)
        idle()
        assertEquals("Still in the page's parts", 0, list.firstShown())
        assertEquals(-DOWN_PX, list.firstTop())

        tap("Биржи")
        assertNull("The exchanges are one page, not a list", fixture.get("rowsList"))
        assertEquals("As far down as the list was", DOWN_PX, (fixture.get("columnScroll") as ScrollState).value)

        tap("Активы")
        val again = fixture.get("rowsList") as RowsList
        assertEquals(0, again.firstShown())
        assertEquals("As far down as the page was", -DOWN_PX, again.firstTop())
    }

    /** Another account starts over the coins, whatever list the last one left. */
    @Test fun anotherAccountStartsOverTheCoins() {
        home()
        tap("Биржи")
        assertTrue(model().exchangesShown)
        model().reset()
        assertTrue(UiNodes.find(home(), "Активы")!!.selected)
    }

    private companion object {
        const val DRAIN_MS = 500L

        /** The fixture's coins held now. */
        const val COINS = 5
        const val SEARCH = "Поиск в портфеле"
        const val SORT = "Сортировка активов"
        const val SETTINGS = "Настройки бирж"

        /** How far the long list is scrolled before the lists change, in px: less than the page's parts are high. */
        const val DOWN_PX = 150

        const val HUNDRED = 100.0

        /** What the fixture's Binance holds, at the exchange's prices. */
        const val BINANCE_TOTAL = 30_029.4

        /** 2026-02-02: balances read then are old whenever the test runs. */
        const val LONG_AGO = 1_770_000_000_000L

        /** Ten more coins: with the fixture's seven, the home page lists them in a list of rows. */
        val MORE = listOf(
            "tether", "binancecoin", "ripple", "usd-coin", "cardano",
            "tron", "avalanche-2", "polkadot", "sui", "litecoin",
        )
    }
}
