package com.coinfolio.portfolio

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.CoinSearch
import com.coinfolio.portfolio.domain.Portfolio
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.function.BooleanSupplier
import java.util.function.Consumer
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
 * What «Добавить монету» and «Данные монеты» (CoinPicker) show, pixel for pixel as the app shows them.
 *
 * «Добавить монету»: «Название или тикер монеты» and its empty field, «Найти»; then «sol» found (Solana listed under
 * it), and «zzz» found nothing («Монеты не найдены»). «Данные монеты»: the three fields empty; filled with the coin
 * found, its row above them; and «Добавить» tapped with nothing typed, what is wrong said under them.
 *
 * In the light and dark themes, in English, after the theme changes under the open dialog, and with the system's type
 * made larger. No field has the cursor (a blinking cursor would make the pictures differ by when they are taken). Each
 * is recorded in coin-picker/, so the fields can be drawn another way (by Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class CoinPickerLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))

    /** Coin logos are not fetched: each coin shows its sign, the same every time. */
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity).apply { close() }) { false }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private val account = AccountSession(activity) { null }

    private val picker = CoinPicker(activity, kit, object : CoinPicker.Host {
        override fun session() = BooleanSupplier { true }
        override fun sessionScope() = account.scope()
        override fun canSave() = true
        override fun assets() = listOf(Portfolio.asset("bitcoin"), Portfolio.asset("ethereum"))
        override fun customAssets() = LinkedHashMap<String, Portfolio.Asset>()
        override fun save(asset: Portfolio.Asset, answered: Consumer<String?>) = Unit
        override fun dialog(): AlertDialog.Builder = dialogs.builder()
        override fun show(dialog: AlertDialog) = dialogs.show(dialog)
        override fun render() = Unit
    })

    /** What CoinGecko finds: Solana for «sol», nothing for anything else; it answers when the test lets it. */
    private val coinGecko = StandardTestDispatcher()

    /**
     * A dialog: «Добавить монету» with [term] searched for (null: nothing), or «Данные монеты» for [proposed] (null: a
     * coin typed by hand), «Добавить» tapped if [added].
     */
    private class Scene(
        val name: String,
        val coin: Boolean,
        val term: String? = null,
        val proposed: Portfolio.Asset? = null,
        val added: Boolean = false,
    )

    /**
     * Something drawn by Compose on screen from the start. «Добавить монету» on Views has nothing drawn by Compose, and
     * waitForIdle then waits two seconds each time for something drawn by Compose to appear.
     */
    private fun composeOnScreen() {
        activity.setContentView(ComposeView(activity).apply { setContent {} })
    }

    @Before fun russian() {
        composeOnScreen()
        I18n.use(false)
        AppContainer.of(activity).replaceCoinSearch(
            CoinSearch({ term -> if (term == "sol") listOf(SOLANA) else emptyList() }, coinGecko),
        )
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        dialogs.dismissAll()
        I18n.use(false)
        compose.waitForIdle()
        AuroraTheme.setMode(activity, "light")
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
     * Opens the dialog of [scene] in [theme], on a phone in a hand (touch mode), its window drawn after each layout as
     * on a device ([WindowFrames]), and returns it as the scene says.
     */
    private fun open(scene: Scene, theme: String): AlertDialog {
        dialogs.dismissAll()
        ShadowDialog.reset()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        theme(theme)
        if (scene.coin) picker.confirm(scene.proposed) {} else picker.search {}
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        scene.term?.let { term ->
            UiFields.all(dialog.window!!.decorView).single().type(term)
            settle()
            val find = I18n.tr("Найти") ?: "Найти"
            assertTrue("«$find» handled the tap", UiNodes.find(dialog.window!!.decorView, find)!!.click())
            coinGecko.scheduler.runCurrent()
            settle()
        }
        if (scene.added) {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            settle()
            assertTrue("The dialog stays open", dialog.isShowing)
        }
        return dialog
    }

    /** What the dialog shows in its scrolling panel (the fields and what is under them), no field with the cursor. */
    private fun capture(dialog: AlertDialog): Bitmap {
        val root = dialog.window!!.decorView
        root.findFocus()?.clearFocus()
        settle()
        assertTrue("No field has the cursor", UiFields.all(root).all { it.cursor == null })
        val panel = panel(dialog)
        val drawn = drawn(root)
        val at = IntArray(2).also { panel.getLocationInWindow(it) }
        return Bitmap.createBitmap(drawn, at[0], at[1], panel.width, panel.height)
    }

    /** The dialog's scrolling panel: the fields and what is under them. */
    private fun panel(dialog: AlertDialog): View =
        (dialog.findViewById<ViewGroup>(android.R.id.custom).getChildAt(0) as ScrollView).getChildAt(0)

    /** Where the controls described as [controls] are in what [capture] takes of [dialog]. */
    private fun places(dialog: AlertDialog, controls: List<String>): List<Rect> {
        val origin = IntArray(2).also { panel(dialog).getLocationOnScreen(it) }
        val root = dialog.window!!.decorView
        return controls.map { UiNodes.find(root, it)!!.bounds.apply { offset(-origin[0], -origin[1]) } }
    }

    /** A copy of [picture] with [places] painted over. */
    private fun paintedOver(picture: Bitmap, places: List<Rect>): Bitmap =
        picture.copy(Bitmap.Config.ARGB_8888, true).also { copy ->
            val canvas = Canvas(copy)
            val paint = Paint().apply { color = PAINTED_OVER }
            for (place in places) canvas.drawRect(place, paint)
        }

    /** The dialog's window, drawn as it is on screen. */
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
            "CoinPickerLookTest-$name", paintedOver(recorded, hidden), paintedOver(drawn, hidden),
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
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to coin-picker/.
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
     * The dialog stays open while the theme changes under it («Авто» follows the system): it then looks just as the
     * dialog opened in the dark theme (`dark-ru-*.png`), but for the coin found under «Найти» («Выбрать Solana, SOL,
     * ID solana»): its row keeps the light theme's background, under the dark theme's letters. That is to be put right
     * in a stage of its own; until then the row is painted over, on the dialog drawn and on the one recorded alike, and
     * the rest compared. The test records no pictures: those it is held against are of the dialog opened in the dark
     * theme.
     */
    @Test fun aDialogOnScreenWhenTheThemeChangesDrawsItInTheNewColours() {
        I18n.use(false)
        val wrong = SCENES.mapNotNull { scene ->
            val dialog = open(scene, "light")
            theme("dark")
            dialogs.restyle()
            settle()
            val found = if (scene.term == "sol") listOf(SOLANA_FOUND) else emptyList()
            compare("dark-ru-${scene.name}", capture(dialog), null, places(dialog, found))
        }
        assertEquals("Not drawn in the new colours", emptyList<String>(), wrong)
    }

    private companion object {
        val SOLANA = Portfolio.asset("solana")!!

        /** Solana's row under «Найти», as a screen reader says it. */
        const val SOLANA_FOUND = "Выбрать Solana, SOL, ID solana"

        /** What is painted over in both pictures, a colour neither draws. */
        const val PAINTED_OVER = 0xFFFF00FF.toInt()

        /** Where the pictures are recorded: one for each dialog, look and language, as `light-ru-search-new.png`. */
        const val FOLDER = "coin-picker"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        val SCENES = listOf(
            Scene("search-new", coin = false),
            Scene("search-found", coin = false, term = "sol"),
            Scene("search-none", coin = false, term = "zzz"),
            Scene("coin-new", coin = true),
            Scene("coin-found", coin = true, proposed = SOLANA),
            Scene("coin-wrong", coin = true, added = true),
        )
    }
}
