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
 * The «Биржи» page on its own: what it shows for connected and unconnected exchanges, what becomes of an
 * exchange's answer that comes after the account changed, and the question asked before an exchange is disconnected
 * (drawn by Compose, KitDialog, and read as a person sees it, UiDialogs).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangesScreenTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private var hidden = false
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

    /** What [screen] shows now, as a fresh page on the screen. */
    private fun shownNow(): List<String> = shown(LinearLayout(activity).also { it.addPart(screen.part()) })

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

    private fun page(): LinearLayout =
        LinearLayout(activity).also { it.addPart(ExchangesScreen(activity, kit, host).part()) }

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
        assertTrue(shown.last().startsWith("Балансы бирж показаны для сверки"))
    }

    @Test fun balancesSitNextToWhatThePortfolioRecords() {
        connectBinance()
        val root = page()
        val shown = shown(root)
        assertTrue(shown.contains("ПОДКЛЮЧЕНА · ТОЛЬКО ЧТЕНИЕ"))
        assertTrue(shown.contains(Formats.money(15100.0)))
        assertTrue(shown.contains("в портфеле " + Formats.quantity(0.5)))
        assertTrue(shown.contains("нет в портфеле"))
        // A fresh snapshot is not reloaded: the refresh button stays enabled.
        assertTrue(UiNodes.find(root, "Обновить")!!.enabled)
    }

    @Test fun anErrorFromTheExchangeIsShownForTheSameAccount() {
        connectBinance()
        gateway.failure = "Неверный ключ"
        screen.refresh("binance")
        answer()
        assertEquals(1, gateway.refreshes)
        assertEquals("The page is asked to draw the answer", 1, requested)
        assertTrue(shownNow().contains("Неверный ключ"))
    }

    @Test fun anAnswerThatComesAfterTheAccountChangedIsDroppedAndTheExchangeCanBeRefreshedAgain() {
        connectBinance()
        gateway.failure = "Неверный ключ"
        screen.refresh("binance")
        session.next()
        answer()
        assertEquals("Nothing is drawn for the old account", 0, requested)
        assertFalse(shownNow().contains("Неверный ключ"))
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
        val shown = shown(page())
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
        tap(page(), "Отключить")
        val question = question()

        assertEquals(listOf("Отключить Binance?", DISCONNECT_TEXT, "Отмена", "Отключить"), said(question))
        press(UiDialogs.negative(question))
        assertFalse(question.isShowing)
        assertTrue("«Отмена» keeps the key", Exchanges.connected(activity, Exchanges.BINANCE))
        val before = renders

        tap(page(), "Отключить")
        press(UiDialogs.positive(question()))
        assertFalse("The key is forgotten", Exchanges.connected(activity, Exchanges.BINANCE))
        assertTrue("The page is drawn again", renders > before)
        assertTrue("Binance is offered again", shownNow().contains("Подключить Binance"))
    }

    @Test fun theDisconnectQuestionIsDrawnByCompose() {
        connectBinance()
        tap(page(), "Отключить")
        assertEquals("KitDialog", question().javaClass.simpleName)
    }

    @Test fun theDisconnectQuestionIsAskedInEnglish() {
        AppLanguage.use(true)
        connectBinance()
        tap(page(), "Disconnect")

        assertEquals(
            listOf("Disconnect Binance?", shownText(DISCONNECT_TEXT), "Cancel", "Disconnect"),
            said(question()),
        )
    }

    private companion object {
        const val DISCONNECT_TEXT =
            "Ключ будет удалён с телефона. Сам ключ на бирже останется — его можно удалить в настройках API биржи."
    }
}
