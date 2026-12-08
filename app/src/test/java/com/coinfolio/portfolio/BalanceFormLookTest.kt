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
import com.coinfolio.portfolio.BalanceForms.Companion.ADJUSTMENT
import com.coinfolio.portfolio.BalanceForms.Companion.FEE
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
 * What the forms of a coin's balance show, pixel for pixel as the app shows them: the coin, «Дата, ДД-ММ-ГГГГ» and
 * its field, «Выбрать дату», the coins and their field, «Комментарий» and its field, the balance now, the change and
 * after it, and the line that says what is wrong. A new fee, a saved one (0.001 BTC), the actual balance (0.5 BTC
 * held), a saved adjustment (+0.01 BTC), and a new fee after «Сохранить» with no coins typed. A new form's date is
 * today's, so it is typed over with 15 March 2026 (the pictures would differ by the day they are taken). In the light
 * and dark themes, in English, after the theme changes under the open form, and with the system's type made larger.
 * No field has the cursor (a blinking cursor would make the pictures differ by when they are taken). Each is recorded
 * in balance-form/, so the fields can be drawn another way (by Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class BalanceFormLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val balance = BalanceForms(activity)

    /**
     * A form: the operation it is for (null: a new fee if [fee], else the actual balance), and whether «Сохранить» was
     * tapped with no coins typed.
     */
    private class Scene(
        val name: String,
        val operation: Portfolio.BalanceOperation?,
        val fee: Boolean,
        val saved: Boolean = false,
    )

    @Before fun russianInDollars() {
        I18n.use(false)
        Formats.currency = "USD"
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        balance.dismissAll()
        I18n.use(false)
        compose.waitForIdle()
        AuroraTheme.setMode(activity, "light")
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the form's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * Opens the form of [scene] in [theme], on a phone in a hand (touch mode), its window drawn after each layout as on
     * a device ([WindowFrames]), and returns it: a new one's date typed over, «Сохранить» tapped if the scene says so.
     */
    private fun open(scene: Scene, theme: String): AlertDialog {
        balance.dismissAll()
        ShadowDialog.reset()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        balance.theme(theme)
        balance.show(scene.operation, scene.fee)
        WindowFrames.drawAfterLayout(ShadowAlertDialog.getLatestAlertDialog().window!!)
        settle()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        if (scene.operation == null) {
            UiFields.all(dialog.window!!.decorView)[DATE].type(DAY)
            settle()
        }
        if (scene.saved) {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            settle()
            assertTrue("The form stays open", dialog.isShowing)
        }
        return dialog
    }

    /** The form's panel in its scrolling view: the coin's row first, then the fields, the balance and the error. */
    private fun form(dialog: AlertDialog): ViewGroup =
        (dialog.findViewById<ViewGroup>(android.R.id.custom).getChildAt(0) as ScrollView).getChildAt(0) as ViewGroup

    /** What the form shows in its scrolling panel (the coin, the fields, the balance, the error), no field focused. */
    private fun capture(dialog: AlertDialog): Bitmap {
        val root = dialog.window!!.decorView
        root.findFocus()?.clearFocus()
        settle()
        assertEquals("No field has the cursor", listOf(null, null, null), UiFields.all(root).map { it.cursor })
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

    /** The recorded picture [name], or null when it is not recorded. */
    private fun recorded(name: String): Bitmap? =
        javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")?.use { BitmapFactory.decodeStream(it) }

    /** Holds [drawn] against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, drawn: Bitmap, out: File?): String? {
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        return differs(name, recorded(name) ?: return "$name: not recorded", drawn)
    }

    /** Holds [drawn] against [recorded], kept as [name] where they differ: what is wrong, or null. */
    private fun differs(name: String, recorded: Bitmap, drawn: Bitmap): String? {
        val kept = DrawnPictures.keepIfDifferent("BalanceFormLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    /** [picture] under its first [top] rows of pixels. */
    private fun under(picture: Bitmap, top: Int): Bitmap =
        Bitmap.createBitmap(picture, 0, top, picture.width, picture.height - top)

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
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to balance-form/.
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
     * The form stays open while the theme changes under it («Авто» follows the system): under the coin's row it then
     * looks just as the form opened in the dark theme (`dark-ru-*.png`), fields, balance and error alike. The coin's
     * sign is left out: it keeps the colours it was drawn in (KitCoinSignLook takes them once, and the dialog's restyle
     * passes it over), a fault of its own, put right on its own.
     */
    @Test fun aFormOnScreenWhenTheThemeChangesDrawsItsFieldsInTheNewColours() {
        I18n.use(false)
        val wrong = SCENES.mapNotNull { scene ->
            val dialog = open(scene, "light")
            balance.theme("dark")
            balance.restyle()
            settle()
            val drawn = capture(dialog)
            val top = form(dialog).getChildAt(0).bottom
            val name = "dark-ru-${scene.name}"
            val recorded = recorded(name) ?: return@mapNotNull "$name: not recorded"
            differs("$name-under-the-coin", under(recorded, top), under(drawn, top))
        }
        assertEquals("Fields not drawn in the new colours", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each form, look and language, as `light-ru-fee.png`. */
        const val FOLDER = "balance-form"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        /** The date field, first of the three; and the day a new form's date is typed over with. */
        const val DATE = 0
        const val DAY = "15-03-2026"

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        val SCENES = listOf(
            Scene("fee", null, fee = true),
            Scene("fee-saved", FEE, fee = true),
            Scene("actual", null, fee = false),
            Scene("adjustment", ADJUSTMENT, fee = false),
            Scene("wrong", null, fee = true, saved = true),
        )
    }
}
