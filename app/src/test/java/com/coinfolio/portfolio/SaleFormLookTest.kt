package com.coinfolio.portfolio

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.CoinForms.Companion.SALE
import com.coinfolio.portfolio.domain.Portfolio
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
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
 * What the sale form shows, pixel for pixel as the app shows it: the coin, «Дата, ДД-ММ-ГГГГ» and its field, «Выбрать
 * дату», the coins sold, the price of one, the dollars received and «Комментарий», each with its field; what is held
 * before and after, what the coins sold cost and the profit; and the line that says what is wrong. A new sale (the
 * price at today's quote), one with 0.1 BTC typed (the dollars received following), a saved one (0.1 BTC at $50,000),
 * and a new one after «Сохранить» with nothing typed. A new form's date is today's, so it is typed over with 15 March
 * 2026 (the pictures would differ by the day they are taken). In the light and dark themes, in English, after the
 * theme changes under the open form, and with the system's type made larger. No field has the cursor (a blinking
 * cursor would make the pictures differ by when they are taken). Each is recorded in sale-form/, so the fields can be
 * drawn another way (by Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class SaleFormLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val coin = CoinForms(activity)

    /**
     * A form: the sale it is for (null: a new sale), the coins typed as sold in a new one, and whether «Сохранить» was
     * tapped with nothing typed.
     */
    private class Scene(
        val name: String,
        val sale: Portfolio.BalanceOperation?,
        val sold: String = "",
        val saved: Boolean = false,
    )

    @Before fun russianInDollars() {
        I18n.use(false)
        Formats.currency = "USD"
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        coin.dismissAll()
        I18n.use(false)
        compose.waitForIdleIfShown()
        AuroraTheme.setMode(activity, "light")
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the form's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * Opens the form of [scene] in [theme], on a phone in a hand (touch mode), its window drawn after each layout as on
     * a device ([WindowFrames]), and returns it: a new one's date typed over, the coins sold typed, «Сохранить» tapped
     * if the scene says so.
     */
    private fun open(scene: Scene, theme: String): AlertDialog {
        coin.dismissAll()
        ShadowDialog.reset()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        coin.theme(theme)
        coin.sale(scene.sale)
        WindowFrames.drawAfterLayout(ShadowAlertDialog.getLatestAlertDialog().window!!)
        settle()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        if (scene.sale == null) {
            UiFields.all(dialog.window!!.decorView)[DATE].type(DAY)
            settle()
        }
        if (scene.sold.isNotEmpty()) {
            UiFields.all(dialog.window!!.decorView)[SOLD].type(scene.sold)
            settle()
        }
        if (scene.saved) {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            settle()
            assertTrue("The form stays open", dialog.isShowing)
        }
        return dialog
    }

    /** The form's panel in its scrolling view: the coin's row first, then the fields, the preview and the error. */
    private fun form(dialog: AlertDialog): ViewGroup =
        (dialog.findViewById<ViewGroup>(android.R.id.custom).getChildAt(0) as ScrollView).getChildAt(0) as ViewGroup

    /** What the form shows in its scrolling panel (the coin, the fields, the preview, the error), no field focused. */
    private fun capture(dialog: AlertDialog): Bitmap {
        val root = dialog.window!!.decorView
        root.findFocus()?.clearFocus()
        // Without the form's scroll bar: with larger type the form is taller than the window shows, and the bar fades
        // in its own time; it is not part of the form.
        (form(dialog).parent as ScrollView).isVerticalScrollBarEnabled = false
        settle()
        assertEquals("No field has the cursor", List(FIELDS) { null }, UiFields.all(root).map { it.cursor })
        val form = form(dialog)
        val drawn = drawn(root)
        val at = IntArray(2).also { form.getLocationInWindow(it) }
        return Bitmap.createBitmap(drawn, at[0], at[1], form.width, form.height)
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

    /** Holds [drawn] against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, drawn: Bitmap, out: File?): String? {
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("SaleFormLookTest-$name", recorded, drawn)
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
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to sale-form/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyStateIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS)

    @Config(fontScale = LARGER_TYPE)
    @Test
    fun largerTypeIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-130-")

    /**
     * On a taller phone: at twice the type the form is higher than a phone of 852dp, and a picture takes what is on
     * screen.
     */
    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE, qualifiers = "w393dp-h1600dp-xxhdpi")
    @Test
    fun largestTypeOnAndroid14IsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-200-android-14-")

    /**
     * The form stays open while the theme changes under it («Авто» follows the system): it then looks just as the form
     * opened in the dark theme (`dark-ru-*.png`), the coin's sign, fields, preview and error alike.
     */
    @Test fun aFormOnScreenWhenTheThemeChangesDrawsItInTheNewColours() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        I18n.use(false)
        val wrong = SCENES.mapNotNull { scene ->
            val dialog = open(scene, "light")
            coin.theme("dark")
            coin.restyle()
            settle()
            compare("dark-ru-${scene.name}", capture(dialog), out)
        }
        assertEquals("Not drawn in the new colours", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-new.png`. */
        const val FOLDER = "sale-form"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        /** The form's five fields; the date, first of them, and the coins sold, second. */
        const val FIELDS = 5
        const val DATE = 0
        const val SOLD = 1

        /** The day a new form's date is typed over with. */
        const val DAY = "15-03-2026"

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        val SCENES = listOf(
            Scene("new", null),
            Scene("sold", null, sold = "0.1"),
            Scene("saved", SALE),
            Scene("wrong", null, saved = true),
        )
    }
}
