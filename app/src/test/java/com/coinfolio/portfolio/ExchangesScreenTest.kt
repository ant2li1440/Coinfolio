package com.coinfolio.portfolio

import android.app.Dialog
import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.ExchangeGateway
import com.coinfolio.portfolio.data.ExchangeRepository
import com.coinfolio.portfolio.data.Exchanges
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * The two pages of the exchanges on their own. «Биржи» (in the settings): each exchange, whether it is connected, and
 * its «Подключить …» or «Отключить», with no balance; the question asked before an exchange is disconnected (drawn by
 * Compose, KitDialog, and read as a person sees it, UiDialogs). The page of one exchange: what that exchange holds and
 * nothing of another. And what becomes of an exchange's answer that comes after the account changed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangesScreenTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private var hidden = false

    /** The open portfolio: the main one. */
    private var book: String? = null
    private var renders = 0
    private var requested = 0

    /** The open account, as the app keeps it; [AccountSession.next] is what opening another one does. */
    private val session = AccountSession(activity) { null }
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { hidden }
        .apply { setPalette(AuroraTheme.palette(activity)) }

    /** Shows the forms as the app does: in a window that has what Compose needs, as wide as the screen. */
    private val dialogs = AccountDialogs(activity, kit, motion) { hidden }
    private val host = object : ExchangesScreen.Host {
        override fun amountsHidden() = hidden
        override fun recordedByTicker() = mapOf("BTC" to 0.5)
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun showForm(dialog: Dialog) = dialogs.showForm(dialog)
        override fun sessionScope() = session.scope()
        override fun showingExchanges() = true
        override fun showingHome() = false
        override fun activeBook() = book
        override fun render() {
            renders++
        }
        override fun requestRender() {
            requested++
        }
        override fun post(action: Runnable) {}
    }

    /** Binance and OKX as the test has them answer: with [failure], or with nothing to say on success. */
    private class Gateway : ExchangeGateway {
        var refreshes = 0
        var connects = 0
        var failure: String? = null

        override fun connect(context: Context, exchange: String, credentials: Exchanges.Credentials) {
            connects++
            failure?.let { throw Exchanges.ExchangeException(it) }
        }

        override fun refresh(context: Context, exchange: String) {
            refreshes++
            failure?.let { throw Exchanges.ExchangeException(it) }
        }
    }

    private val gateway = Gateway()

    /** Where the calls to the exchanges run: they wait there until the test lets the exchange answer. */
    private val exchange = StandardTestDispatcher()
    private val screen = ExchangesScreen(activity, kit, host)

    @Before fun russian() {
        AppLanguage.use(false)
        AppContainer.of(activity).replaceExchanges(ExchangeRepository(activity, gateway, exchange))
    }

    /** The exchange answers the calls made so far, and the screen hears it. */
    private fun answer() {
        exchange.scheduler.runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** What «Биржи» of [screen] shows now, as a fresh page on the screen. */
    private fun shownNow(): List<String> = shown(LinearLayout(activity).also { it.addPart(screen.part()) })

    /** What the page of Binance of [screen] shows now, as a fresh page on the screen. */
    private fun binanceNow(): List<String> =
        shown(LinearLayout(activity).also { it.addPart(screen.exchangePart(Exchanges.BINANCE)) })

    /** The texts of [page] on the screen, Views or Compose, as a screen reader finds them. */
    private fun shown(page: View): List<String> = UiNodes.texts(onScreen(page)).map { it.value }

    /**
     * The forms close, the page leaves the screen and what it left scheduled runs: a Compose page left with a frame
     * pending would hold up Compose in the tests that follow.
     */
    @After fun drain() {
        dialogs.dismissAll()
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        activity.setContentView(View(activity))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
    }

    /** «Биржи»: where the exchanges are connected and disconnected. */
    private fun page(): LinearLayout =
        LinearLayout(activity).also { it.addPart(ExchangesScreen(activity, kit, host).part()) }

    /** The page of [exchange]: what it holds. */
    private fun exchangePage(exchange: String = Exchanges.BINANCE): LinearLayout =
        LinearLayout(activity).also { it.addPart(ExchangesScreen(activity, kit, host).exchangePart(exchange)) }

    /** [page] on the screen: its texts and buttons, Views or Compose, as a screen reader finds them. */
    private fun onScreen(page: View): View {
        activity.setContentView(page)
        shadowOf(Looper.getMainLooper()).idle()
        return page
    }

    /** Connected as far as the page can tell: a stored key and a fresh balance snapshot. */
    private fun connectBinance(at: Long = System.currentTimeMillis()) {
        activity.getSharedPreferences("coinfolio_exchange_keys_v1", Context.MODE_PRIVATE).edit()
            .putString("binance", "sealed").commit()
        val balances = JSONArray()
            .put(JSONObject().put("asset", "BTC").put("quantity", 0.25).put("price", 60000.0))
            .put(JSONObject().put("asset", "USDT").put("quantity", 100.0).put("price", 1.0))
        activity.getSharedPreferences("coinfolio_exchanges_v1", Context.MODE_PRIVATE).edit()
            .putString("snapshot/binance", JSONObject().put("at", at).put("balances", balances).toString()).commit()
    }

    @Test fun unconnectedExchangesOfferOnlyTheConnectButton() {
        val shown = shown(page())
        assertTrue(shown.contains("Подключить Binance"))
        assertTrue(shown.contains("Подключить OKX"))
        assertTrue(shown.contains("Подключить Bybit"))
        assertTrue(shown.contains("Подключить Coinbase"))
        assertTrue(shown.contains("Подключить Kraken"))
        assertEquals(5, shown.count { it == "НЕ ПОДКЛЮЧЕНА" })
        assertTrue(shown.first().startsWith("Подключение только для чтения"))
    }

    /**
     * «Биржи» is where exchanges are connected and disconnected, and nothing else: a connected exchange says it is
     * connected and offers «Отключить», with no total, no balance, no time and no «Обновить»; and opening the page
     * asks the exchange for nothing.
     */
    @Test fun theSettingsPageShowsNoBalanceOfAConnectedExchange() {
        connectBinance(at = STALE)
        val root = page()
        val shown = shown(root)
        assertEquals(
            listOf(
                "Binance", "ПОДКЛЮЧЕНА · ТОЛЬКО ЧТЕНИЕ", "Отключить",
                "OKX", "НЕ ПОДКЛЮЧЕНА", "Подключить OKX",
                "Bybit", "НЕ ПОДКЛЮЧЕНА", "Подключить Bybit",
                "Coinbase", "НЕ ПОДКЛЮЧЕНА", "Подключить Coinbase",
                "Kraken", "НЕ ПОДКЛЮЧЕНА", "Подключить Kraken",
            ),
            shown.drop(1),
        )
        assertNotNull("«Отключить» is said with its exchange", UiNodes.find(root, "Отключить Binance"))
        answer()
        assertEquals("Nothing is asked of the exchange, however old its balances", 0, gateway.refreshes)
    }

    @Test fun balancesSitNextToWhatThePortfolioRecords() {
        connectBinance()
        val root = exchangePage()
        val shown = shown(root)
        assertTrue(shown.contains("ПОДКЛЮЧЕНА · ТОЛЬКО ЧТЕНИЕ"))
        assertTrue(shown.contains(Formats.money(15100.0)))
        assertTrue(shown.contains("в портфеле " + Formats.quantity(0.5)))
        assertTrue(shown.contains("нет в портфеле"))
        assertTrue(shown.last().startsWith("Балансы биржи входят в стоимость портфеля, в котором она подключена. "))
        assertTrue(shown.last().endsWith("Если те же монеты записаны и покупками, они посчитаны дважды."))
        // A fresh snapshot is not reloaded: the refresh button stays enabled.
        assertTrue(UiNodes.find(root, "Обновить")!!.enabled)
    }

    /**
     * The page of an exchange shows that exchange alone: with Binance and OKX connected, the page of Binance has
     * Binance's coins and not OKX's, no name of another exchange, and no button that connects or disconnects one.
     */
    @Test fun thePageOfAnExchangeShowsThatExchangeAlone() {
        connectBinance()
        connect(Exchanges.OKX, "ETH" to 5.0)
        val binance = shown(exchangePage(Exchanges.BINANCE))
        assertTrue(binance.toString(), binance.containsAll(listOf("BTC", "USDT", Formats.money(15100.0))))
        assertFalse("None of OKX's coins: $binance", "ETH" in binance)
        val others = listOf("OKX", "Bybit", "Coinbase", "Kraken")
        val named = binance.filter { text -> others.any { it in text } }
        assertEquals("No other exchange: $binance", emptyList<String>(), named)
        assertEquals(listOf("Обновить"), buttonsOf(exchangePage(Exchanges.BINANCE)))

        val okx = shown(exchangePage(Exchanges.OKX))
        assertTrue(okx.toString(), okx.containsAll(listOf("ETH", Formats.money(15000.0))))
        assertFalse("None of Binance's coins: $okx", "BTC" in okx || "USDT" in okx)
    }

    /** An old snapshot is refreshed as the page of its exchange opens, and of that exchange only. */
    @Test fun openingThePageOfAnExchangeRefreshesItsOldBalances() {
        connectBinance(at = STALE)
        connect(Exchanges.OKX, "ETH" to 5.0, at = STALE)
        val root = exchangePage(Exchanges.BINANCE)
        val shown = shown(root)
        assertTrue(shown.toString(), shown.any { it.startsWith("Обновляем… · обновлено") })
        assertFalse("«Обновить» waits while Binance answers", UiNodes.find(root, "Обновить")!!.enabled)
        answer()
        assertEquals("Binance alone was asked", 1, gateway.refreshes)
    }

    /**
     * What the home page asks for as it shows its list of the exchanges: the old balances of the connected exchanges
     * are read anew, once while the exchange answers; fresh ones are not, nor those whose last reading failed (that
     * is tried again by «Обновить»).
     */
    @Test fun oldBalancesOfConnectedExchangesAreReadAnewOnce() {
        connectBinance(at = STALE)
        connect(Exchanges.OKX, "ETH" to 5.0, at = System.currentTimeMillis())
        gateway.failure = "Биржа не отвечает"
        screen.refreshStale()
        screen.refreshStale()
        answer()
        assertEquals("Binance alone, and once while it answers", 1, gateway.refreshes)
        screen.refreshStale()
        answer()
        assertEquals("A reading that failed is not tried again by itself", 1, gateway.refreshes)
    }

    /** The page of an exchange that is not connected (any more) says so and offers to connect it. */
    @Test fun thePageOfAnExchangeNotConnectedOffersToConnectIt() {
        val root = exchangePage(Exchanges.OKX)
        assertEquals("НЕ ПОДКЛЮЧЕНА", shown(root).first())
        assertEquals(listOf("Подключить OKX"), buttonsOf(root))
    }

    /** The buttons of [page], as a screen reader says them. */
    private fun buttonsOf(page: View): List<String> =
        UiNodes.all(onScreen(page)).filter { it.button }.map { it.description }

    /** [exchange] connected, with one [holding] (an asset and how much of it) at a price of 3000, as it was [at]. */
    private fun connect(exchange: String, holding: Pair<String, Double>, at: Long = System.currentTimeMillis()) {
        activity.getSharedPreferences("coinfolio_exchange_keys_v1", Context.MODE_PRIVATE).edit()
            .putString(exchange, "sealed").commit()
        val balances = JSONArray()
            .put(JSONObject().put("asset", holding.first).put("quantity", holding.second).put("price", 3000.0))
        activity.getSharedPreferences("coinfolio_exchanges_v1", Context.MODE_PRIVATE).edit()
            .putString("snapshot/$exchange", JSONObject().put("at", at).put("balances", balances).toString()).commit()
    }

    @Test fun anErrorFromTheExchangeIsShownForTheSameAccount() {
        connectBinance()
        gateway.failure = "Неверный ключ"
        screen.refresh("binance")
        answer()
        assertEquals(1, gateway.refreshes)
        assertEquals("The page is asked to draw the answer", 1, requested)
        assertTrue("On the page of the exchange", binanceNow().contains("Неверный ключ"))
        assertTrue("And where it is connected", shownNow().contains("Неверный ключ"))
    }

    @Test fun anAnswerThatComesAfterTheAccountChangedIsDroppedAndTheExchangeCanBeRefreshedAgain() {
        connectBinance()
        gateway.failure = "Неверный ключ"
        screen.refresh("binance")
        session.next()
        answer()
        assertEquals("Nothing is drawn for the old account", 0, requested)
        assertFalse(binanceNow().contains("Неверный ключ"))
        // Whether the old account's call reached the exchange is not the point: the next one must.
        val asked = gateway.refreshes
        screen.refresh("binance")
        answer()
        assertEquals("No longer busy: the exchange is asked again", asked + 1, gateway.refreshes)
    }

    /** The form for [exchange], opened by its button on the page. */
    private fun opened(exchange: String): Dialog {
        val page = onScreen(LinearLayout(activity).also { it.addPart(screen.part()) })
        assertTrue(UiNodes.find(page, "Подключить $exchange")!!.click())
        shadowOf(Looper.getMainLooper()).idle()
        return ShadowDialog.getLatestDialog()
    }

    /** The form for [exchange] with a key typed in and «Подключить» pressed. */
    private fun connect(exchange: String): Dialog {
        val form = opened(exchange)
        // Its fields as a screen reader finds them, EditTexts or drawn by Compose (UiFields).
        val fields = UiFields.all(form.window!!.decorView)
        fields[0].type("key")
        fields[1].type("secret")
        UiDialogs.positive(form).press()
        return form
    }

    /** The labels of [dialog]'s buttons in their places: negative, positive, neutral; null where none is. */
    private fun buttons(dialog: Dialog): List<String?> = listOf(UiDialogs.negative(dialog), UiDialogs.positive(dialog),
        UiDialogs.neutral(dialog)).map { button -> button.text.takeIf { button.shown } }

    /** The form of an exchange offers «Отмена» and «Подключить», and nothing more. */
    @Test fun theConnectFormOffersCancelAndConnect() {
        val form = opened("Binance")
        assertEquals("Подключить Binance", UiDialogs.title(form))
        assertEquals(listOf("Отмена", "Подключить", null), buttons(form))
    }

    /** «Отмена» closes the form: no key is checked or kept, and the page is not drawn again. */
    @Test fun cancelClosesTheConnectFormAndChecksNoKey() {
        val form = opened("OKX")
        assertTrue(UiDialogs.negative(form).press())
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("«Отмена» closes the form", form.isShowing)
        answer()
        assertEquals("No key is checked", 0, gateway.connects)
        assertFalse(Exchanges.connected(activity, Exchanges.OKX))
        assertEquals(0, renders)
    }

    @Test fun theConnectFormIsDrawnByCompose() {
        assertEquals("KitDialog", opened("Binance").javaClass.simpleName)
    }

    @Test fun aRejectedKeyIsExplainedInTheFormForTheSameAccount() {
        gateway.failure = "Ключ с правом торговли не подходит"
        val form = connect("Binance")
        answer()
        assertEquals(1, gateway.connects)
        assertTrue("The form stays open", form.isShowing)
        compose.waitForIdleIfShown() // the error line is drawn by Compose, which shows a new text on its next frame
        val said = UiNodes.texts(form.window!!.decorView).map { it.value }
        assertTrue(said.toString(), said.contains("Ключ с правом торговли не подходит"))
        assertEquals(0, renders)
    }

    @Test fun anAcceptedKeyClosesTheFormAndDrawsThePageForTheSameAccount() {
        val form = connect("Binance")
        answer()
        assertEquals(1, gateway.connects)
        assertFalse(form.isShowing)
        assertEquals(1, renders)
    }

    /** The exchange is counted in the portfolio open when it is connected: here the main one. */
    @Test fun anExchangeIsCountedInThePortfolioItIsConnectedIn() {
        connect("Binance")
        assertFalse("Not before its key is accepted", Exchanges.hasBook(activity, Exchanges.BINANCE))
        answer()
        assertTrue(Exchanges.hasBook(activity, Exchanges.BINANCE))
        assertNull(Exchanges.book(activity, Exchanges.BINANCE))

        book = "b1"
        connect("OKX")
        answer()
        assertEquals("b1", Exchanges.book(activity, Exchanges.OKX))
        assertNull("Binance stays where it was connected", Exchanges.book(activity, Exchanges.BINANCE))
    }

    /** A key that is refused connects nothing, so there is nothing to count in a portfolio. */
    @Test fun aRejectedKeyGivesTheExchangeNoPortfolio() {
        gateway.failure = "Ключ с правом торговли не подходит"
        connect("Binance")
        answer()
        assertFalse(Exchanges.hasBook(activity, Exchanges.BINANCE))
    }

    @Test fun aKeyCheckedAfterTheAccountChangedClosesTheFormAndDrawsNothing() {
        val form = connect("Binance")
        session.next()
        answer()
        assertFalse("The form of the old account is closed", form.isShowing)
        assertEquals("Nothing is drawn for the old account", 0, renders)
    }

    @Test fun hiddenAmountsHideBalancesAndPortfolioQuantities() {
        connectBinance()
        hidden = true
        val shown = shown(exchangePage())
        assertFalse(shown.contains(Formats.money(15100.0)))
        assertFalse(shown.any { it.startsWith("в портфеле") })
        assertTrue(shown.count { it == ExchangesScreen.PRIVATE_VALUE } >= 3)
    }

    /** Taps the button a screen reader calls [description] on [page]. */
    private fun tap(page: View, description: String) {
        val button = UiNodes.find(onScreen(page), description)
        assertTrue("«$description» handled the tap", button!!.click())
    }

    /** The question shown last, once Compose has drawn its part of it. */
    private fun question(): Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    /** What [dialog] says: its title, its message and its buttons from the one that goes back. */
    private fun said(dialog: Dialog) = listOf(
        UiDialogs.title(dialog),
        UiDialogs.message(dialog),
        UiDialogs.negative(dialog).text,
        UiDialogs.positive(dialog).text,
    )

    private fun press(button: UiDialogs.Button) {
        button.press()
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    @Test fun disconnectingAsksFirstAndForgetsTheKeyOnlyOnYes() {
        connectBinance()
        tap(page(), "Отключить Binance")
        val question = question()

        assertEquals(listOf("Отключить Binance?", DISCONNECT_TEXT, "Отмена", "Отключить"), said(question))
        press(UiDialogs.negative(question))
        assertFalse(question.isShowing)
        assertTrue("«Отмена» keeps the key", Exchanges.connected(activity, Exchanges.BINANCE))
        val before = renders

        tap(page(), "Отключить Binance")
        press(UiDialogs.positive(question()))
        assertFalse("The key is forgotten", Exchanges.connected(activity, Exchanges.BINANCE))
        assertTrue("The page is drawn again", renders > before)
        assertTrue("Binance is offered again", shownNow().contains("Подключить Binance"))
    }

    @Test fun theDisconnectQuestionIsDrawnByCompose() {
        connectBinance()
        tap(page(), "Отключить Binance")
        assertEquals("KitDialog", question().javaClass.simpleName)
    }

    @Test fun theDisconnectQuestionIsAskedInEnglish() {
        AppLanguage.use(true)
        connectBinance()
        tap(page(), "Disconnect Binance")

        assertEquals(
            listOf("Disconnect Binance?", shownText(DISCONNECT_TEXT), "Cancel", "Disconnect"),
            said(question()),
        )
    }

    private companion object {
        /** A snapshot old enough to be refreshed as the page of its exchange opens. */
        const val STALE = 1_770_000_000_000L // 2026-02-02

        const val DISCONNECT_TEXT =
            "Ключ будет удалён с телефона. Сам ключ на бирже останется — его можно удалить в настройках API биржи."
    }
}
