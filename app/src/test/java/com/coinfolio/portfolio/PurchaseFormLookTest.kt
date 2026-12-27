package com.coinfolio.portfolio

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.CoinForms.Companion.COIN
import com.coinfolio.portfolio.CoinForms.Companion.PURCHASE
import com.coinfolio.portfolio.domain.Deal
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
 * What the purchase form shows, pixel for pixel as the app shows it, all of the screen it fills: the back arrow and
 * the heading; the coin; the rows of the date (with its calendar), the currency the purchase is paid in (with the
 * button that opens their list), the price, the coins, what was paid and, for a purchase not in USD, the rate, each an
 * icon, a label and a field (or what is chosen); the price times the coins and the difference; «Подставить цену ×
 * количество»; the line that says what is wrong; «Отмена» and «✓  Добавить» («✓  Сохранить»). A new purchase, one with
 * $60,000 and 0.1 BTC typed (what was paid following them), a saved one (0.1 BTC at $50,000, $5,010 paid), a new
 * purchase after «✓  Добавить» with nothing typed, and a saved one in euros (0.1 BTC at €48,000, €4,810 paid, $1.25 a
 * euro). A new form's date is today's, so it is typed over with 15 March 2026 (the pictures
 * would differ by the day they are taken). In the light and dark themes, in English, after the theme changes under the
 * open form, and with the system's type made larger. No field has the cursor (a blinking cursor would make the
 * pictures differ by when they are taken). Each is recorded in purchase-form/, so the fields can be drawn another way
 * (by Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class PurchaseFormLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val coin = CoinForms(activity)

    /**
     * A form: the purchase it is for (null: a new purchase), the price and the coins typed in a new one, and whether
     * «✓  Добавить» was tapped with nothing typed.
     */
    private class Scene(
        val name: String,
        val purchase: Portfolio.Purchase?,
        val price: String = "",
        val coins: String = "",
        val saved: Boolean = false,
    )

    @Before fun russianInDollars() {
        AppLanguage.use(false)
        Formats.currency = "USD"
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        coin.dismissAll()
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

    /**
     * Opens the form of [scene] in [theme], on a phone in a hand (touch mode), its window drawn after each layout as on
     * a device ([WindowFrames]), and returns it: a new one's date typed over, the price and the coins typed, «✓  Add»
     * tapped if the scene says so.
     */
    private fun open(scene: Scene, theme: String): Dialog {
        coin.dismissAll()
        ShadowDialog.reset()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        coin.theme(theme)
        coin.purchase(scene.purchase)
        val dialog = ShadowDialog.getLatestDialog()
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        val root = dialog.window!!.decorView
        if (scene.purchase == null) {
            UiDates.fields(root)[DATE].type(DAY)
            settle()
        }
        if (scene.price.isNotEmpty()) {
            UiDates.fields(root)[PRICE].type(scene.price)
            UiDates.fields(root)[COINS].type(scene.coins)
            settle()
        }
        if (scene.saved) {
            val add = UiNodes.all(root).single { it.description in ADD }
            assertTrue("«✓  Добавить» is tapped", add.click())
            settle()
            assertTrue("The form stays open", dialog.isShowing)
        }
        return dialog
    }

    /**
     * The form, all of its window's content: the heading first, the buttons last, the rest of the screen under them
     * (once a column of Views in a ScrollView filling the window, now one view drawn by Compose).
     */
    private fun form(dialog: Dialog): View = dialog.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)

    /** What the form shows, no field focused. */
    private fun capture(dialog: Dialog): Bitmap {
        val root = dialog.window!!.decorView
        root.findFocus()?.clearFocus()
        settle()
        val fields = UiDates.fields(root)
        assertEquals("No field has the cursor", List(fields.size) { null }, fields.map { it.cursor })
        val form = form(dialog)
        val drawn = drawn(root)
        val at = IntArray(2).also { form.getLocationInWindow(it) }
        val height = minOf(form.height, drawn.height - at[1])
        return Bitmap.createBitmap(drawn, at[0], at[1], form.width, height)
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

    /** Holds [drawn] against its recorded picture [name]: what is wrong, or null. What is drawn is written to [out]. */
    private fun compare(name: String, drawn: Bitmap, out: File?): String? {
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("PurchaseFormLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    private fun assertDrawnAsRecorded(runs: List<Pair<String, Boolean>>, type: String = "") {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in runs) {
            AppLanguage.use(english)
            for (scene in SCENES) {
                val name = "$type$theme-${if (english) "en" else "ru"}-${scene.name}"
                compare(name, capture(open(scene, theme)), out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to purchase-form/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyStateIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS)

    @Config(fontScale = LARGER_TYPE)
    @Test
    fun largerTypeIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-130-")

    /**
     * On a taller phone: at twice the type the form is higher than what a phone of 852dp shows, and a picture takes
     * what is on screen.
     */
    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE, qualifiers = "w393dp-h1600dp-xxhdpi")
    @Test
    fun largestTypeOnAndroid14IsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-200-android-14-")

    /**
     * The form stays open while the theme changes under it («Авто» follows the system): it then looks just as the form
     * opened in the dark theme (`dark-ru-*.png`), its icon buttons too, the back arrow («Закрыть форму») and the
     * calendar («Выбрать дату»). The test records no pictures: those it is held against are of the form opened in the
     * dark theme.
     */
    @Test fun aFormOnScreenWhenTheThemeChangesDrawsItInTheNewColours() {
        AppLanguage.use(false)
        val wrong = SCENES.mapNotNull { scene ->
            val dialog = open(scene, "light")
            coin.theme("dark")
            coin.restyle()
            settle()
            compare("dark-ru-${scene.name}", capture(dialog), null)
        }
        assertEquals("Not drawn in the new colours", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-new.png`. */
        const val FOLDER = "purchase-form"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        /** The form's fields: the date, the price, the coins, what was paid (and the rate, not in USD). */
        const val DATE = 0
        const val PRICE = 1
        const val COINS = 2

        /** The button that writes a new purchase, in Russian and English. */
        val ADD = listOf("✓  Добавить", "✓  Add")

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
            Scene("typed", null, price = "60000", coins = "0.1"),
            Scene("saved", PURCHASE),
            Scene("wrong", null, saved = true),
            Scene("deal", Portfolio.Purchase("buy2", COIN, 0.1, "2026-03-15", Deal("EUR", 48_000.0, 4_810.0, 1.25))),
        )
    }
}
