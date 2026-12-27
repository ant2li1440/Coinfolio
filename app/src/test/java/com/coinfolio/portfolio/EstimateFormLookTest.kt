package com.coinfolio.portfolio

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.Estimate
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.HeldRecords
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
import org.robolectric.shadows.ShadowDialog

/**
 * What «Исправить оценку» shows, pixel for pixel as the app shows it: of two ether Bybit was first seen with (what
 * the app estimated, the day and the price to say, the rule of the day, where it is kept); of the same after
 * «Сохранить» with a day later than the app saw them (what is wrong, over the rule); of an estimate
 * corrected before (what was said in the fields, the app's own estimate in the note); and of an ether that went
 * from OKX (the price alone). In the light theme in Russian and the dark one in English. No field has the cursor.
 * Recorded in estimate-form/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class EstimateFormLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }

    private val forms = EstimateForms(activity, { kit.formLook() }, object : EstimateForms.Host {
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun showForm(dialog: Dialog) = dialogs.showForm(dialog)
        override fun show(dialog: Dialog) = dialogs.show(dialog)
        override fun held() = HELD
        override fun symbol(coin: String) = "ETH"
        override fun requireRevealed() = true
    })

    /** A form: the record it is of, and the day typed before «Сохранить» was tapped (null: nothing was). */
    private class Scene(val name: String, val id: String, val late: String? = null)

    @Before fun russianInDollars() {
        AppLanguage.use(false)
        Formats.currency = "USD"
        Formats.rounded = false
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        dialogs.dismissAll()
        AppLanguage.use(false)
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

    /** Opens the form of [scene] in [theme], on a phone in a hand, its window drawn after each layout. */
    private fun open(scene: Scene, theme: String): Dialog {
        dialogs.dismissAll()
        ShadowDialog.reset()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        AuroraTheme.setMode(activity, theme)
        kit.setPalette(AuroraTheme.palette(activity))
        forms.show(scene.id)
        WindowFrames.drawAfterLayout(ShadowDialog.getLatestDialog().window!!)
        settle()
        val dialog = ShadowDialog.getLatestDialog()
        if (scene.late != null) {
            UiDates.fields(dialog.window!!.decorView).first().type(scene.late)
            UiDialogs.positive(dialog).press()
            settle()
            assertTrue("The form stays open", dialog.isShowing)
        }
        return dialog
    }

    /** What the form shows in its scrolling panel, no field with the cursor. */
    private fun capture(dialog: Dialog): Bitmap {
        val root = dialog.window!!.decorView
        root.findFocus()?.clearFocus()
        settle()
        assertTrue("No field has the cursor", UiDates.fields(root).all { it.cursor == null })
        return DialogForms.cut(drawn(root), dialog)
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
        val kept = DrawnPictures.keepIfDifferent("EstimateFormLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyStateIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            AppLanguage.use(english)
            for (scene in SCENES) {
                val name = "$theme-${if (english) "en" else "ru"}-${scene.name}"
                compare(name, capture(open(scene, theme)), out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to estimate-form/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        /** Two ether Bybit was first seen with, a quarter said to be bought earlier and cheaper, one gone from OKX. */
        val HELD = HeldRecords(
            listOf(
                Portfolio.Purchase("seen", "ethereum", 2.0, 3_000.0, "2026-03-05", 6_000.0),
                Portfolio.Purchase("fixed", "ethereum", 0.25, 1_800.0, "2025-11-20", 450.0),
            ),
            listOf(Portfolio.BalanceOperation.sale("left", "ethereum", 1.0, 3_100.0, 3_100.0, "2026-04-01", "")),
            setOf("seen", "left"),
            sources = mapOf("seen" to Exchanges.BYBIT, "fixed" to Exchanges.BYBIT, "left" to Exchanges.OKX),
            corrected = mapOf("fixed" to Estimate("2026-02-14", 2_900.0)),
        )

        /** Where the pictures are recorded: one for each form, look and language, as `light-ru-came.png`. */
        const val FOLDER = "estimate-form"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        val RUNS = listOf("light" to false, "dark" to true)

        val SCENES = listOf(
            Scene("came", "seen"),
            Scene("late", "seen", late = "06-03-2026"),
            Scene("corrected", "fixed"),
            Scene("went", "left"),
        )
    }
}
