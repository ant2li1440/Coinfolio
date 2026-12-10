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
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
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
 * What the swap form shows, pixel for pixel as the app shows it: «Отдаёте BTC», «Дата, ДД-ММ-ГГГГ» and the coins given,
 * each with its field; the button that chooses the coin received; the coins received and the trade's value, each with
 * its field; what is left, the profit and the cost; and the line that says what is wrong. A new swap; one with
 * Ethereum chosen and 0.1 BTC given (the value filled in, the coins received empty: their field shows its hint); one
 * with 2 ETH received typed too; and a new one after «Сохранить» with nothing typed. The date is today's, so it is
 * typed over with 15 March 2026 (the pictures would differ by the day they are taken). In the light and dark themes,
 * in English, after the theme changes under the open form, and with the system's type made larger. No field has the
 * cursor (a blinking cursor would make the pictures differ by when they are taken). Each is recorded in swap-form/, so
 * the fields can be drawn another way (by Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class SwapFormLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val coin = CoinForms(activity)

    /**
     * A form: the coin chosen as received (null: none), the coins typed as given and as received, and whether
     * «Сохранить» was tapped with nothing typed.
     */
    private class Scene(
        val name: String,
        val received: String? = null,
        val given: String = "",
        val coins: String = "",
        val saved: Boolean = false,
    )

    @Before fun russianInDollars() {
        I18n.use(false)
        Formats.currency = "USD"
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest), where it draws ([composing]). */
    @After fun close() {
        val composed = composing()
        coin.dismissAll()
        I18n.use(false)
        if (composed) compose.waitForIdleIfShown()
        AuroraTheme.setMode(activity, "light")
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the form's motion ends; Compose's queue too, where it draws. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        if (composing()) compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * Whether Compose draws in the activity or the form. With nothing of it on screen its wait (waitForIdle) sits two
     * seconds at each call for something to come; the form, drawn by views alone, would take that at each step.
     */
    private fun composing(): Boolean =
        listOfNotNull(activity.window.decorView, ShadowAlertDialog.getLatestAlertDialog()?.window?.decorView)
            .any(::composes)

    private fun composes(view: View): Boolean =
        view is ViewRootForTest || view is ViewGroup && (0 until view.childCount).any { composes(view.getChildAt(it)) }

    /**
     * Opens the form of [scene] in [theme], on a phone in a hand (touch mode), its window drawn after each layout as on
     * a device ([WindowFrames]), and returns it: the date typed over, the coin received chosen (with the form's button
     * and the coin picker), the coins given and received typed, «Сохранить» tapped if the scene says so.
     */
    private fun open(scene: Scene, theme: String): AlertDialog {
        coin.dismissAll()
        ShadowDialog.reset()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        coin.theme(theme)
        coin.swap()
        WindowFrames.drawAfterLayout(ShadowAlertDialog.getLatestAlertDialog().window!!)
        settle()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        val root = dialog.window!!.decorView
        UiFields.all(root)[DATE].type(DAY)
        settle()
        scene.received?.let { received ->
            assertTrue(UiNodes.find(root, I18n.tr(CHOOSE)!!)!!.click())
            settle()
            coin.pick(received)
            settle()
        }
        for ((at, typed) in listOf(GIVEN to scene.given, RECEIVED to scene.coins)) {
            if (typed.isEmpty()) continue
            UiFields.all(root)[at].type(typed)
            settle()
        }
        if (scene.saved) {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            settle()
            assertTrue("The form stays open", dialog.isShowing)
        }
        return dialog
    }

    /** The form's panel in its scrolling view: the coin given first, then the fields, the preview and the error. */
    private fun form(dialog: AlertDialog): ViewGroup =
        (dialog.findViewById<ViewGroup>(android.R.id.custom).getChildAt(0) as ScrollView).getChildAt(0) as ViewGroup

    /** What the form shows in its scrolling panel (the fields, the button, the preview, the error), none focused. */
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
        val kept = DrawnPictures.keepIfDifferent("SwapFormLookTest-$name", recorded, drawn)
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
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to swap-form/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyStateIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS)

    @Config(fontScale = LARGER_TYPE)
    @Test
    fun largerTypeIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-130-")

    /**
     * On a taller phone: at twice the type the form is a little higher than what a phone of 852dp shows, and a picture
     * takes what is on screen.
     */
    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE, qualifiers = "w393dp-h1600dp-xxhdpi")
    @Test
    fun largestTypeOnAndroid14IsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-200-android-14-")

    /**
     * The form stays open while the theme changes under it («Авто» follows the system): it then looks just as the form
     * opened in the dark theme (`dark-ru-*.png`), the fields, button, preview and error alike.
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
        const val FOLDER = "swap-form"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        /** The form's four fields: the date, the coins given, the coins received (and the value). */
        const val FIELDS = 4
        const val DATE = 0
        const val GIVEN = 1
        const val RECEIVED = 2

        /** The button that opens the coin picker for the coin received. */
        const val CHOOSE = "Выбрать монету, которую получаете"

        /** The day a new form's date is typed over with. */
        const val DAY = "15-03-2026"

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        val SCENES = listOf(
            Scene("new"),
            Scene("chosen", received = "ethereum", given = "0.1"),
            Scene("typed", received = "ethereum", given = "0.1", coins = "2"),
            Scene("wrong", saved = true),
        )
    }
}
