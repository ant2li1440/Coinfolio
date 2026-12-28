package com.coinfolio.portfolio

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.ExchangeGateway
import com.coinfolio.portfolio.data.ExchangeRepository
import com.coinfolio.portfolio.data.Exchanges
import java.time.Duration
import kotlinx.coroutines.test.StandardTestDispatcher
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * The text fields of «Подключить Binance» and «Подключить OKX» (ExchangesScreen), opened from the «Биржи» page as the
 * app shows a form (AccountDialogs.showForm), on a phone in a hand (touch mode).
 *
 * «API Key»: shown as it is typed, the keyboard suggesting no words. «Secret Key»: hidden as it is typed. OKX asks for
 * its «Passphrase» too, hidden as well. «Подключить» sends the key and the secret without the spaces around them, the
 * passphrase as it is typed, and says it is checking the key, unusable and muted until the exchange answers; a key the
 * exchange accepts closes the form and draws the page again, one it refuses is explained in the form, which stays
 * open, «Подключить» in the accent colour again.
 *
 * A tap on a field gives it the cursor after its text; delete at the very start deletes what is after it, as
 * NumberField has it. In English the form says so too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class ExchangeConnectFieldsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity).apply { close() }) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }

    /** The open account, as the app keeps it. */
    private val account = AccountSession(activity) { null }

    /** How many times the page was drawn again. */
    private var renders = 0

    private val screen = ExchangesScreen(activity, kit, object : ExchangesScreen.Host {
        override fun amountsHidden() = false
        override fun recordedByTicker() = emptyMap<String, Double>()
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun showForm(dialog: Dialog) = dialogs.showForm(dialog)
        override fun sessionScope() = account.scope()
        override fun showingExchanges() = true
        override fun showingHome() = false
        override fun render() {
            renders++
        }
        override fun requestRender() = Unit
        override fun post(action: Runnable) = Unit
    })

    /** The exchanges as the test has them answer: each key they were sent, refused with [failure] if set. */
    private class Gateway : ExchangeGateway {
        val sent = mutableListOf<Exchanges.Credentials>()
        val exchanges = mutableListOf<String>()
        var failure: String? = null

        override fun connect(context: Context, exchange: String, credentials: Exchanges.Credentials) {
            sent += credentials
            exchanges += exchange
            failure?.let { throw Exchanges.ExchangeException(it) }
        }

        override fun refresh(context: Context, exchange: String) = Unit
    }

    private val gateway = Gateway()

    /** Where the exchanges are asked: the check waits there until the test lets the exchange answer. */
    private val exchange = StandardTestDispatcher()

    @Before fun russian() {
        AppLanguage.use(false)
        AppContainer.of(activity).replaceExchanges(ExchangeRepository(activity, gateway, exchange))
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        dialogs.dismissAll()
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        activity.setContentView(View(activity))
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the dialog's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * The form of [exchange] («Binance» or «OKX»), opened by its button on the «Биржи» page, on a phone in a hand
     * (touch mode), its window drawn after each layout as on a device ([WindowFrames]).
     */
    private fun form(exchange: String): Dialog {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        val page = LinearLayout(activity).also { it.addPart(screen.part()) }
        activity.setContentView(page)
        settle()
        val button = Texts.get(activity, R.string.connect_exchange, exchange)
        assertTrue("«$button» handled the tap", UiNodes.find(page, button)!!.click())
        val form = ShadowDialog.getLatestDialog()
        WindowFrames.drawAfterLayout(form.window!!)
        settle()
        return form
    }

    /** The form's text fields, as many as [count]. */
    private fun fields(form: Dialog, count: Int): List<UiFields.Field> =
        UiFields.all(form.window!!.decorView).also { assertEquals("Text fields", count, it.size) }

    private fun keyboard(form: Dialog): Int? = UiFields.keyboard(form.window!!.decorView)

    private fun texts(form: Dialog): List<String> = UiNodes.texts(form.window!!.decorView).map { it.value }

    /**
     * A finger's tap on the form's field [at] of [count], just inside its text's start (in the first character, where
     * a field that kept the finger's place would put the cursor before the end).
     */
    private fun tap(form: Dialog, at: Int, count: Int) {
        val root = form.window!!.decorView
        val origin = IntArray(2).also { root.getLocationOnScreen(it) }
        val bounds = fields(form, count)[at].bounds
        val x = bounds.left + activity.resources.displayMetrics.density * TEXT_START_DP + 2 - origin[0]
        val y = bounds.exactCenterY() - origin[1]
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, time, action, x, y, 0)
            root.dispatchTouchEvent(event)
            event.recycle()
        }
        settle()
    }

    /**
     * Types [keys] at the cursor one key at a time, as the system's keyboard types them, the form drawn after each.
     */
    private fun press(form: Dialog, keys: String) {
        for (key in keys) {
            assertTrue("A field has the cursor for «$key»", UiFields.press(form.window!!.decorView, key.toString()))
            settle()
        }
    }

    /** Types each of [typed] in its field of the form's [count]. */
    private fun fill(form: Dialog, typed: List<String>, count: Int) {
        for ((at, text) in typed.withIndex()) {
            tap(form, at, count)
            press(form, text)
        }
    }

    /** «Подключить» of the form tapped. */
    private fun connect(form: Dialog) {
        UiDialogs.positive(form).press()
        settle()
    }

    /** The exchange answers the checks asked for so far, and the form hears it. */
    private fun answer() {
        exchange.scheduler.runCurrent()
        settle()
    }

    @Test fun binanceAsksForItsKeyAndSecret() {
        val form = form("Binance")
        assertEquals("Подключить Binance", UiDialogs.title(form))
        assertTrue(texts(form).toString(), texts(form).containsAll(listOf("API Key", "Secret Key")))
        assertFalse("Binance has no passphrase", texts(form).contains("Passphrase"))
        assertEquals("Empty", listOf("", ""), fields(form, 2).map { it.text })
        assertEquals("The secret is hidden", listOf(false, true), fields(form, 2).map { it.hidden })
        for ((at, expected) in listOf(KEY_KEYBOARD, HIDDEN_KEYBOARD).withIndex()) {
            tap(form, at, 2)
            assertEquals("The keyboard of field $at", expected, keyboard(form))
        }
    }

    @Test fun okxAsksForItsPassphraseToo() {
        val form = form("OKX")
        assertEquals("Подключить OKX", UiDialogs.title(form))
        val labels = listOf("API Key", "Secret Key", "Passphrase")
        assertTrue(texts(form).toString(), texts(form).containsAll(labels))
        assertEquals("Empty", listOf("", "", ""), fields(form, 3).map { it.text })
        val hidden = fields(form, 3).map { it.hidden }
        assertEquals("The secret and passphrase are hidden", listOf(false, true, true), hidden)
        for ((at, expected) in listOf(KEY_KEYBOARD, HIDDEN_KEYBOARD, HIDDEN_KEYBOARD).withIndex()) {
            tap(form, at, 3)
            assertEquals("The keyboard of field $at", expected, keyboard(form))
        }
    }

    @Test fun bybitAsksForItsKeyAndSecretWithItsOwnSteps() {
        val form = form("Bybit")
        assertEquals("Подключить Bybit", UiDialogs.title(form))
        val said = listOf(
            "На Bybit: Профиль → API → Создать новый ключ → Системный ключ API. " +
                "Разрешения: «Только чтение» (Read-Only). Отметьте и «Earn», если храните монеты в Earn.",
            "Ключ с правом торговли или вывода Coinfolio не примет.",
            "API Key",
            "Secret Key",
        )
        assertTrue(texts(form).toString(), texts(form).containsAll(said))
        assertFalse("Bybit has no passphrase", texts(form).contains("Passphrase"))
        assertEquals("The secret is hidden", listOf(false, true), fields(form, 2).map { it.hidden })
        fill(form, listOf(" key-3 ", " secret-3 "), 2)
        connect(form)
        answer()
        assertEquals(listOf("bybit"), gateway.exchanges)
        val sent = gateway.sent.single()
        assertEquals(listOf("key-3", "secret-3", ""), listOf(sent.key, sent.secret, sent.passphrase))
    }

    @Test fun coinbaseAsksForItsKeyIdAndSecretWithItsOwnSteps() {
        val form = form("Coinbase")
        assertEquals("Подключить Coinbase", UiDialogs.title(form))
        val said = listOf(
            "На Coinbase: портал разработчика CDP (portal.cdp.coinbase.com) → API Keys → Create API key. " +
                "Разрешения: только «View». Подходит ключ Ed25519 (по умолчанию) или ECDSA. " +
                "Вставьте ID ключа (или его имя у ECDSA) и секрет целиком; у ECDSA — со строками BEGIN и END.",
            "Ключ с правом торговли или вывода Coinfolio не примет.",
            "API Key ID",
            "API Key Secret",
        )
        assertTrue(texts(form).toString(), texts(form).containsAll(said))
        assertFalse("Coinbase has no passphrase", texts(form).contains("Passphrase"))
        assertFalse("Coinbase names its fields its own way", texts(form).contains("Secret Key"))
        assertEquals("The secret is hidden", listOf(false, true), fields(form, 2).map { it.hidden })
        fill(form, listOf(" organizations/o/apiKeys/k ", " -----BEGIN EC PRIVATE KEY----- "), 2)
        connect(form)
        answer()
        assertEquals(listOf("coinbase"), gateway.exchanges)
        val sent = gateway.sent.single()
        assertEquals(
            listOf("organizations/o/apiKeys/k", "-----BEGIN EC PRIVATE KEY-----", ""),
            listOf(sent.key, sent.secret, sent.passphrase),
        )
    }

    @Test fun krakenAsksForItsApiKeyAndPrivateKeyWithItsOwnSteps() {
        val form = form("Kraken")
        assertEquals("Подключить Kraken", UiDialogs.title(form))
        val said = listOf(
            "На Kraken: Настройки → API → Создать ключ API (Create API key). Разрешения: только «Query Funds» " +
                "(просмотр средств). Вставьте API Key и Private Key целиком. " +
                "Для Coinfolio лучше создать отдельный ключ.",
            "Ключ с правом торговли или вывода Coinfolio не примет.",
            "API Key",
            "Private Key",
        )
        assertTrue(texts(form).toString(), texts(form).containsAll(said))
        assertFalse("Kraken has no passphrase", texts(form).contains("Passphrase"))
        assertFalse("Kraken names its secret its own way", texts(form).contains("Secret Key"))
        assertEquals("The private key is hidden", listOf(false, true), fields(form, 2).map { it.hidden })
        fill(form, listOf(" kraken-key ", " a3Jha2Vu+c2VjcmV0/w== "), 2)
        connect(form)
        answer()
        assertEquals(listOf("kraken"), gateway.exchanges)
        val sent = gateway.sent.single()
        assertEquals(
            listOf("kraken-key", "a3Jha2Vu+c2VjcmV0/w==", ""),
            listOf(sent.key, sent.secret, sent.passphrase),
        )
    }

    @Test fun theKeyAndSecretAreSentWithoutTheSpacesAroundThemAndThePassphraseAsTyped() {
        val form = form("OKX")
        fill(form, listOf(" key-1 ", " secret-1 ", " pass 1 "), 3)
        connect(form)
        answer()
        val sent = gateway.sent.single()
        assertEquals(listOf("key-1", "secret-1", " pass 1 "), listOf(sent.key, sent.secret, sent.passphrase))
        assertFalse("An accepted key closes the form", form.isShowing)
        assertEquals("The page is drawn again", 1, renders)
    }

    /** The one colour [form]'s «Подключить» is drawn in (its pixels apart from those around its label). */
    private fun inkOf(form: Dialog): Int {
        val root = form.window!!.decorView
        val picture = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(picture))
        val at = IntArray(2).also { root.getLocationOnScreen(it) }
        val box = Rect(UiDialogs.positive(form).bounds).apply { offset(-at[0], -at[1]) }
        val around = picture.getPixel(box.left, box.top)
        val counts = HashMap<Int, Int>()
        for (y in box.top until box.bottom) {
            for (x in box.left until box.right) {
                val pixel = picture.getPixel(x, y)
                if (pixel != around) counts.merge(pixel, 1, Int::plus)
            }
        }
        return counts.maxBy { it.value }.key
    }

    // Real drawing, so the colour of «Подключить» can be read.
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun theFormSaysItIsCheckingTheKeyAndExplainsARefusedOne() {
        gateway.failure = "Ключ с правом торговли не подходит"
        val form = form("Binance")
        fill(form, listOf("key", "secret"), 2)
        connect(form)
        assertTrue(texts(form).toString(), texts(form).contains("Проверяем ключ…"))
        assertFalse("One check at a time", UiDialogs.positive(form).enabled)
        assertEquals("«Подключить» looks unusable: muted", kit.muted, inkOf(form))
        answer()
        assertTrue(texts(form).toString(), texts(form).contains("Ключ с правом торговли не подходит"))
        assertFalse(texts(form).contains("Проверяем ключ…"))
        assertTrue("The key can be checked again", UiDialogs.positive(form).enabled)
        assertEquals("«Подключить» in the accent colour again", kit.accent, inkOf(form))
        assertTrue("The form stays open", form.isShowing)
        assertEquals("Nothing is drawn", 0, renders)
    }

    @Test fun aTapGivesAFieldTheCursorAfterItsText() {
        val form = form("OKX")
        val typed = listOf("key", "secret", "pass")
        fill(form, typed, 3)
        for ((at, text) in typed.withIndex()) {
            tap(form, at, 3)
            val expected = List(3) { if (it == at) text.length else null }
            assertEquals("Field $at has the cursor after its text", expected, fields(form, 3).map { it.cursor })
        }
    }

    /**
     * Delete with the cursor at the very start of the key or the secret deletes what is after it, however the keyboard
     * deletes (as NumberField has it), and «Подключить» sends what is left.
     */
    @Test fun deleteAtTheStartDeletesWhatIsAfterIt() {
        val form = form("Binance")
        val root = form.window!!.decorView
        fill(form, listOf("xkey", "xsecret"), 2)
        val ways = listOf(UiFields.Deleting.TEXT, UiFields.Deleting.KEY, UiFields.Deleting.HARD_KEY)
        for (at in listOf(KEY, SECRET)) {
            tap(form, at, 2)
            fields(form, 2)[at].place(0)
            settle()
            val length = fields(form, 2)[at].text.length
            for ((deleted, how) in ways.withIndex()) {
                assertTrue("$how at the start: a field has the cursor", UiFields.delete(root, how))
                settle()
                // The length only: a hidden field may show what is typed as dots.
                assertEquals("$how at the start of field $at", length - deleted - 1, fields(form, 2)[at].text.length)
                assertEquals("$how at the start keeps the cursor there", 0, fields(form, 2)[at].cursor)
            }
        }
        connect(form)
        answer()
        assertEquals(listOf("y", "cret"), gateway.sent.map { it.key } + gateway.sent.map { it.secret })
    }

    /**
     * The form lets the keyboard open: a dialog without a text field in its view at first keeps it away from its
     * window (AlertController).
     */
    @Test fun theKeyboardCanOpen() {
        for (exchange in listOf("Binance", "OKX")) {
            val flags = form(exchange).window!!.attributes.flags
            assertEquals("Window flags of $exchange", 0, flags and (FLAG_ALT_FOCUSABLE_IM or FLAG_NOT_FOCUSABLE))
            dialogs.dismissAll()
        }
    }

    @Test fun inEnglishTheFormSaysSoToo() {
        AppLanguage.use(true)
        val form = form("OKX")
        assertEquals("Connect OKX", UiDialogs.title(form))
        val said = listOf(
            "On OKX: Profile → API → Create API key. Permissions: only “Read”. Set a passphrase and save the key.",
            "Coinfolio will not accept a key that can trade or withdraw.",
            "API Key",
            "Secret Key",
            "Passphrase",
        )
        assertTrue(texts(form).toString(), texts(form).containsAll(said))
        assertEquals("Connect", UiDialogs.positive(form).text)
        assertEquals("Cancel", UiDialogs.negative(form).text)
        fill(form, listOf("key", "secret", "pass"), 3)
        connect(form)
        assertTrue(texts(form).toString(), texts(form).contains("Checking the key…"))
    }

    private companion object {
        const val KEY = 0
        const val SECRET = 1

        val KEY_KEYBOARD = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        val HIDDEN_KEYBOARD = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

        /** Where a field's text starts: 12dp in from the field's left edge (KitFieldFit.FORM). */
        const val TEXT_START_DP = 12

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
    }
}
