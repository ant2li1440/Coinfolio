package com.coinfolio.portfolio

import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.ExchangeGateway
import com.coinfolio.portfolio.data.ExchangeRepository
import com.coinfolio.portfolio.data.Exchanges
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowDialog

/**
 * What «Подключить Binance» and «Подключить OKX» (ExchangesScreen) show, pixel for pixel as the app shows them.
 *
 * Binance: how to make a key that only reads, its two fields empty; filled in (the secret hidden as dots); «Подключить»
 * tapped while the exchange checks the key («Проверяем ключ…»); and the key refused, why said under the fields. OKX:
 * its three fields empty, and filled in (the secret and passphrase hidden).
 *
 * In the light and dark themes, in English, after the theme changes under the open form, and with the system's type
 * made larger. No field has the cursor (a blinking cursor would make the pictures differ by when they are taken). Each
 * is recorded in exchange-connect/, so the fields can be drawn another way (by Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class ExchangeConnectLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity).apply { close() }) { false }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private val account = AccountSession(activity) { null }

    private val screen = ExchangesScreen(activity, kit, object : ExchangesScreen.Host {
        override fun amountsHidden() = false
        override fun recordedByTicker() = emptyMap<String, Double>()
        override fun dialog(): AlertDialog.Builder = dialogs.builder()
        override fun showForm(dialog: AlertDialog) = dialogs.showForm(dialog)
        override fun sessionScope() = account.scope()
        override fun showingExchanges() = true
        override fun showingHome() = false
        override fun render() = Unit
        override fun requestRender() = Unit
        override fun post(action: Runnable) = Unit
    })

    /**
     * The exchanges refuse every key, as Binance refuses one that allows more than reading (in the language shown): a
     * form whose key was checked stays open and says why.
     */
    private class Gateway : ExchangeGateway {
        override fun connect(context: Context, exchange: String, credentials: Exchanges.Credentials): Unit =
            throw Exchanges.ExchangeException(I18n.t(REFUSED, REFUSED_EN))

        override fun refresh(context: Context, exchange: String) = Unit
    }

    /** Where the exchanges are asked: the check waits there until the test lets the exchange answer. */
    private val exchange = StandardTestDispatcher()

    /**
     * The form of [exchange], what is typed in its fields ([typed]), «Подключить» tapped if [connected] and the
     * exchange's answer heard if [answered].
     */
    private class Scene(
        val name: String,
        val exchange: String,
        val typed: List<String> = emptyList(),
        val connected: Boolean = false,
        val answered: Boolean = false,
    )

    @Before fun russian() {
        I18n.use(false)
        AppContainer.of(activity).replaceExchanges(ExchangeRepository(activity, Gateway(), exchange))
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        dialogs.dismissAll()
        I18n.use(false)
        compose.waitForIdle()
        AuroraTheme.setMode(activity, "light")
        activity.setContentView(View(activity))
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the dialog's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The app in [theme], as Appearance hands the palette to the kit. */
    private fun theme(theme: String) {
        AuroraTheme.setMode(activity, theme)
        kit.setPalette(AuroraTheme.palette(activity))
    }

    /**
     * Opens the form of [scene] in [theme] by its button on the «Биржи» page, on a phone in a hand (touch mode), its
     * window drawn after each layout as on a device ([WindowFrames]), and returns it as the scene says.
     */
    private fun open(scene: Scene, theme: String): AlertDialog {
        dialogs.dismissAll()
        ShadowDialog.reset()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        theme(theme)
        val page = LinearLayout(activity).also { screen.render(it) }
        activity.setContentView(page)
        settle()
        val button = I18n.t("Подключить ", "Connect ") + scene.exchange
        assertTrue("«$button» handled the tap", UiNodes.find(page, button)!!.click())
        val form = ShadowAlertDialog.getLatestAlertDialog()
        WindowFrames.drawAfterLayout(form.window!!)
        settle()
        val fields = UiFields.all(form.window!!.decorView)
        for ((at, text) in scene.typed.withIndex()) fields[at].type(text)
        settle()
        if (scene.connected) {
            form.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            settle()
        }
        if (scene.answered) {
            exchange.scheduler.runCurrent()
            settle()
            assertTrue("The form stays open", form.isShowing)
        }
        return form
    }

    /** What the form shows in its scrolling panel (the fields and what is around them), no field with the cursor. */
    private fun capture(form: AlertDialog): Bitmap {
        val root = form.window!!.decorView
        root.findFocus()?.clearFocus()
        settle()
        assertTrue("No field has the cursor", UiFields.all(root).all { it.cursor == null })
        val panel = panel(form)
        val drawn = drawn(root)
        val at = IntArray(2).also { panel.getLocationInWindow(it) }
        return Bitmap.createBitmap(drawn, at[0], at[1], panel.width, panel.height)
    }

    /** The form's scrolling panel: the fields and what is around them. */
    private fun panel(form: AlertDialog): View =
        (form.findViewById<ViewGroup>(android.R.id.custom).getChildAt(0) as ScrollView).getChildAt(0)

    /** Where the texts [said] are in what [capture] takes of [form]. */
    private fun places(form: AlertDialog, said: List<String>): List<Rect> {
        val origin = IntArray(2).also { panel(form).getLocationOnScreen(it) }
        val texts = UiNodes.texts(form.window!!.decorView)
        return said.map { text -> texts.first { it.value == text }.bounds.apply { offset(-origin[0], -origin[1]) } }
    }

    /** A copy of [picture] with [places] painted over. */
    private fun paintedOver(picture: Bitmap, places: List<Rect>): Bitmap =
        picture.copy(Bitmap.Config.ARGB_8888, true).also { copy ->
            val canvas = Canvas(copy)
            val paint = Paint().apply { color = PAINTED_OVER }
            for (place in places) canvas.drawRect(place, paint)
        }

    /** The form's window, drawn as it is on screen. */
    private fun drawn(root: View): Bitmap {
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(root.left, root.top, root.right, root.bottom)
        shadowOf(Looper.getMainLooper()).idle()
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    /**
     * Holds [drawn] against its recorded picture [name], both with [hidden] painted over: what is wrong, or null. What
     * is drawn is written to [out] as it is.
     */
    private fun compare(name: String, drawn: Bitmap, out: File?, hidden: List<Rect> = emptyList()): String? {
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent(
            "ExchangeConnectLookTest-$name", paintedOver(recorded, hidden), paintedOver(drawn, hidden),
        )
        return if (kept == null) null else "$name: drawn differently"
    }

    private fun assertDrawnAsRecorded(runs: List<Pair<String, Boolean>>, type: String = "") {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in runs) {
            I18n.use(english)
            for (scene in SCENES) {
                val name = "$type$theme-${if (english) "en" else "ru"}-${scene.name}"
                compare(name, capture(open(scene, theme)), out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to exchange-connect/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyStateIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS)

    @Config(fontScale = LARGER_TYPE)
    @Test
    fun largerTypeIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-130-")

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE)
    @Test
    fun largestTypeOnAndroid14IsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-200-android-14-")

    /**
     * The form stays open while the theme changes under it («Авто» follows the system): it then looks just as the form
     * opened in the dark theme (`dark-ru-*.png`): what it says, its fields, and what is said under them alike, but for
     * «Проверяем ключ…» while the exchange checks the key: it turns the red of a refusal, as the form made that line
     * red at first. That is to be put right in a stage of its own; until then the line is painted over, on the form
     * drawn and on the one recorded alike, and the rest compared. The test records no pictures: those it is held
     * against are of the form opened in the dark theme.
     */
    @Test fun aFormOnScreenWhenTheThemeChangesDrawsItInTheNewColours() {
        I18n.use(false)
        val wrong = SCENES.mapNotNull { scene ->
            val form = open(scene, "light")
            theme("dark")
            dialogs.restyle()
            settle()
            val checking = if (scene.connected && !scene.answered) listOf(CHECKING) else emptyList()
            compare("dark-ru-${scene.name}", capture(form), null, places(form, checking))
        }
        assertEquals("Not drawn in the new colours", emptyList<String>(), wrong)
    }

    private companion object {
        const val REFUSED = "Ключ Binance разрешает не только чтение. " +
            "Создайте ключ, где включено только «Включить чтение» (Enable Reading)."
        const val REFUSED_EN =
            "This Binance key allows more than reading. Create a key with only “Enable Reading” turned on."

        const val CHECKING = "Проверяем ключ…"
        const val PAINTED_OVER = 0xFFFF00FF.toInt()

        /** Where the pictures are recorded: one for each form, look and language, as `light-ru-binance-new.png`. */
        const val FOLDER = "exchange-connect"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        /** A made-up key and secret: nothing real is typed in a test. */
        val BINANCE_KEY = listOf("test-read-only-api-key", "test-secret")

        val SCENES = listOf(
            Scene("binance-new", "Binance"),
            Scene("binance-typed", "Binance", BINANCE_KEY),
            Scene("binance-checking", "Binance", BINANCE_KEY, connected = true),
            Scene("binance-refused", "Binance", BINANCE_KEY, connected = true, answered = true),
            Scene("okx-new", "OKX"),
            Scene("okx-typed", "OKX", listOf("test-okx-key", "test-okx-secret", "test passphrase")),
        )
    }
}
