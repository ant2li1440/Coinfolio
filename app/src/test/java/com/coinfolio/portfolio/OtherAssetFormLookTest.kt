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
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.function.BooleanSupplier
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
 * What the form of an asset other than coins shows, pixel for pixel as the app shows it: «Название (например, «Вклад в
 * банке»)» and its field, «Стоимость», the currencies and the value's field under them, and the line that says what is
 * wrong. A new asset (empty, in dollars), a saved one («Сейф», 500.0 in roubles), and a new one after «Сохранить» with
 * nothing typed. In the light and dark themes, in English, after the theme changes under the open form, and with the
 * system's type made larger. No field has the cursor (a blinking cursor would make the pictures differ by when they are
 * taken). Each is recorded in other-asset-form/, so the fields can be drawn another way (by Compose) and shown to look
 * the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class OtherAssetFormLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }

    private val screen = OtherAssetsScreen(activity, kit, motion, object : OtherAssetsScreen.Host {
        override fun amountsHidden() = false
        override fun ledgerReady() = true
        override fun otherAssets() = listOf(SAFE)
        override fun snapshot(): PortfolioAnalytics.Snapshot? = null
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun openOperations(coin: String) = Unit
        override fun openOtherAssets() = Unit
        override fun render() = Unit
        override fun canEdit() = true
        override fun session() = BooleanSupplier { true }
        override fun save(asset: Portfolio.OtherAsset) = Unit
        override fun delete(id: String) = Unit
        override fun dialog(): AlertDialog.Builder = dialogs.builder()
        override fun showForm(dialog: AlertDialog) = dialogs.showForm(dialog)
    })

    /** A form: the asset it is for (null: a new one), and whether «Сохранить» was tapped with nothing typed. */
    private class Scene(val name: String, val asset: Portfolio.OtherAsset?, val saved: Boolean = false)

    @Before fun russianInDollars() {
        I18n.use(false)
        Formats.currency = "USD"
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        dialogs.dismissAll()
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

    /** The app in [theme], as Appearance hands the palette to the kit. */
    private fun theme(theme: String) {
        AuroraTheme.setMode(activity, theme)
        kit.setPalette(AuroraTheme.palette(activity))
    }

    /**
     * Opens the form of [scene] in [theme], on a phone in a hand (touch mode), its window drawn after each layout as on
     * a device ([WindowFrames]), and returns it, «Сохранить» tapped if the scene says so.
     */
    private fun open(scene: Scene, theme: String): AlertDialog {
        dialogs.dismissAll()
        ShadowDialog.reset()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        theme(theme)
        screen.showEditor(scene.asset)
        WindowFrames.drawAfterLayout(ShadowAlertDialog.getLatestAlertDialog().window!!)
        settle()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        if (scene.saved) {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            settle()
            assertTrue("The form stays open", dialog.isShowing)
        }
        return dialog
    }

    /** What the form shows in its scrolling panel (the fields, the currencies, the error), no field with the cursor. */
    private fun capture(dialog: AlertDialog): Bitmap {
        val root = dialog.window!!.decorView
        root.findFocus()?.clearFocus()
        settle()
        assertEquals("No field has the cursor", listOf(null, null), UiFields.all(root).map { it.cursor })
        val form = (dialog.findViewById<ViewGroup>(android.R.id.custom).getChildAt(0) as ScrollView).getChildAt(0)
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
        val kept = DrawnPictures.keepIfDifferent("OtherAssetFormLookTest-$name", recorded, drawn)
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
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to other-asset-form/.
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
     * opened in the dark theme (`dark-ru-*.png`), fields, currencies and error alike.
     */
    @Test fun aFormOnScreenWhenTheThemeChangesDrawsItsFieldsInTheNewColours() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        I18n.use(false)
        val wrong = SCENES.mapNotNull { scene ->
            val dialog = open(scene, "light")
            theme("dark")
            dialogs.restyle()
            settle()
            compare("dark-ru-${scene.name}", capture(dialog), out)
        }
        assertEquals("Fields not drawn in the new colours", emptyList<String>(), wrong)
    }

    private companion object {
        val SAFE = Portfolio.OtherAsset("safe", "Сейф", 500.0, "RUB")

        /** Where the pictures are recorded: one for each form, look and language, as `light-ru-new.png`. */
        const val FOLDER = "other-asset-form"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        val SCENES = listOf(Scene("new", null), Scene("saved", SAFE), Scene("wrong", null, saved = true))
    }
}
