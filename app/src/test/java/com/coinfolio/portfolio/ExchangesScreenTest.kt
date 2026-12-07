package com.coinfolio.portfolio

import android.app.AlertDialog
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

/**
 * The «Биржи» page on its own: what it shows for connected and unconnected exchanges, and what becomes of an
 * exchange's answer that comes after the account changed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangesScreenTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private var hidden = false
    private var renders = 0
    private var requested = 0

    /** The open account, as the app keeps it; [AccountSession.next] is what opening another one does. */
    private val session = AccountSession(activity) { null }
    private val kit = ViewKit(activity, AuroraMotion(activity, activity.getSharedPreferences("m", 0)),
        CoinLogoLoader(activity)) { hidden }.apply { setPalette(AuroraTheme.palette(activity)) }
    private val host = object : ExchangesScreen.Host {
        override fun amountsHidden() = hidden
        override fun recordedByTicker() = mapOf("BTC" to 0.5)
        override fun dialog() = AlertDialog.Builder(activity)
        override fun showForm(dialog: AlertDialog) = dialog.show()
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
        I18n.use(false)
        AppContainer.of(activity).replaceExchanges(ExchangeRepository(activity, gateway, exchange))
    }

    /** The exchange answers the calls made so far, and the screen hears it. */
    private fun answer() {
        exchange.scheduler.runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** What [screen] shows now, as a fresh page on the screen. */
    private fun shownNow(): List<String> = shown(LinearLayout(activity).also { screen.render(it) })

    /** The texts of [page] on the screen, Views or Compose, as a screen reader finds them. */
    private fun shown(page: View): List<String> = UiNodes.texts(onScreen(page)).map { it.value }

    /**
     * The page leaves the screen and what it left scheduled runs: a Compose page left with a frame pending
     * would hold up Compose in the tests that follow.
     */
    @After fun drain() {
        activity.setContentView(View(activity))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
    }

    private fun page(): LinearLayout = LinearLayout(activity).also { ExchangesScreen(activity, kit, host).render(it) }

    /** [page] on the screen: its texts and buttons, Views or Compose, as a screen reader finds them. */
    private fun onScreen(page: View): View {
        activity.setContentView(page)
        shadowOf(Looper.getMainLooper()).idle()
        return page
    }

    private fun views(v: View, out: MutableList<View> = mutableListOf()): List<View> {
        out += v
        if (v is ViewGroup) for (i in 0 until v.childCount) views(v.getChildAt(i), out)
        return out
    }

    /** The texts of a form, which is drawn with Views. */
    private fun texts(v: View, out: MutableList<String> = mutableListOf()): List<String> {
        if (v is TextView) out += v.text.toString()
        if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out)
        return out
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
        assertEquals(2, shown.count { it == "НЕ ПОДКЛЮЧЕНА" })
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

    /** The form for [exchange] with a key typed in and «Подключить» pressed. */
    private fun connect(exchange: String): AlertDialog {
        val page = onScreen(LinearLayout(activity).also { screen.render(it) })
        assertTrue(UiNodes.find(page, "Подключить $exchange")!!.click())
        shadowOf(Looper.getMainLooper()).idle()
        val form = ShadowAlertDialog.getLatestAlertDialog()
        val fields = views(form.window!!.decorView).filterIsInstance<EditText>()
        fields[0].setText("key")
        fields[1].setText("secret")
        form.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        return form
    }

    @Test fun aRejectedKeyIsExplainedInTheFormForTheSameAccount() {
        gateway.failure = "Ключ с правом торговли не подходит"
        val form = connect("Binance")
        answer()
        assertEquals(1, gateway.connects)
        assertTrue("The form stays open", form.isShowing)
        assertTrue(texts(form.window!!.decorView).contains("Ключ с правом торговли не подходит"))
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
}
