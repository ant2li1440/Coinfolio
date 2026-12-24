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
import com.coinfolio.portfolio.domain.Portfolio
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.function.BooleanSupplier
import java.util.function.Consumer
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
 * What «Выберите монету» (CoinPicker.choose) shows, pixel for pixel as the app shows it, all of the screen it fills:
 * the back arrow and the heading, the row to search in, the coins (each its sign, its name and ticker, its CoinGecko
 * id and an arrow) and, at the bottom, «Добавить монету». As it opens, with every coin the app knows; with «t» typed
 * (the coins found, the best first); and with words that find no coin (what it says then).
 *
 * In the light and dark themes, in English, after the theme changes under the open page, and with the system's type
 * made larger. No field has the cursor (a blinking cursor would make the pictures differ by when they are taken).
 * Each is recorded in coin-choice/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class CoinChoiceLookTest {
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
        override fun assets(): List<Portfolio.Asset> = Portfolio.ASSETS
        override fun customAssets() = LinkedHashMap<String, Portfolio.Asset>()
        override fun save(asset: Portfolio.Asset, answered: Consumer<String?>) = Unit
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun show(dialog: Dialog) = dialogs.show(dialog)
        override fun render() = Unit
    })

    /** The page with [words] typed in its search. */
    private class Scene(val name: String, val words: String = "", val other: Boolean = false)

    @Before fun russian() = AppLanguage.use(false)

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        dialogs.dismissAll()
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        AuroraTheme.setMode(activity, "light")
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The app in [theme], as Appearance gives it: the activity's theme, and the palette handed to the kit. */
    private fun theme(theme: String) {
        AuroraTheme.setMode(activity, theme)
        AuroraTheme.applyThemeResource(activity)
        kit.setPalette(AuroraTheme.palette(activity))
    }

    /**
     * Opens the page of [scene] in [theme] on a phone in a hand (touch mode), its window drawn after each layout as on
     * a device ([WindowFrames]), with the scene's words typed in its search.
     */
    private fun open(scene: Scene, theme: String): Dialog {
        dialogs.dismissAll()
        ShadowDialog.reset()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        theme(theme)
        if (scene.other) picker.choose(null, {}) {} else picker.choose {}
        val dialog = ShadowDialog.getLatestDialog()
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        if (scene.words.isNotEmpty()) {
            UiFields.all(dialog.window!!.decorView).single().type(scene.words)
            settle()
        }
        return dialog
    }

    /** The page, all of its window's content. */
    private fun page(dialog: Dialog): View = dialog.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)

    /** What the page shows, the search without the cursor. */
    private fun capture(dialog: Dialog): Bitmap {
        val root = dialog.window!!.decorView
        root.findFocus()?.clearFocus()
        settle()
        assertEquals("The search has no cursor", listOf(null), UiFields.all(root).map { it.cursor })
        val page = page(dialog)
        val drawn = drawn(root)
        val at = IntArray(2).also { page.getLocationInWindow(it) }
        val height = minOf(page.height, drawn.height - at[1])
        return Bitmap.createBitmap(drawn, at[0], at[1], page.width, height)
    }

    /** The page's window, drawn as it is on screen. */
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
        val kept = DrawnPictures.keepIfDifferent("CoinChoiceLookTest-$name", recorded, drawn)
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
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to coin-choice/.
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
     * The page stays open while the theme changes under it («Авто» follows the system): it then looks just as the page
     * opened in the dark theme (`dark-ru-*.png`). The test records no pictures: those it is held against are of the
     * page opened in the dark theme.
     */
    @Test fun aPageOnScreenWhenTheThemeChangesDrawsItInTheNewColours() {
        AppLanguage.use(false)
        val wrong = SCENES.mapNotNull { scene ->
            val dialog = open(scene, "light")
            theme("dark")
            dialogs.restyle()
            settle()
            compare("dark-ru-${scene.name}", capture(dialog), null)
        }
        assertEquals("Not drawn in the new colours", emptyList<String>(), wrong)
    }

    /**
     * Every coin the app knows does not fit on the screen: the page fills the window, its first coin is under the
     * search, only the coins that fit are drawn (the rest are scrolled to), and «Добавить монету» stays in sight at
     * the bottom of the page, under the last coin drawn.
     */
    @Test fun aLongListLeavesAddACoinInSightAtTheBottom() {
        val dialog = open(SCENES.first(), "light")
        val root = dialog.window!!.decorView
        val page = page(dialog)
        val top = IntArray(2).also(page::getLocationInWindow)[1]
        assertEquals("The page fills the window", root.height, top + page.height)
        val listed = UiCoinChoice.listed(root)
        assertEquals("bitcoin", listed.first())
        assertTrue("Only what fits is drawn: $listed", listed.size < Portfolio.ASSETS.size)
        val nodes = UiNodes.all(root)
        val add = nodes.single { it.description == "Добавить монету" }
        val search = UiFields.all(root).single()
        val coins = nodes.filter { it.description.startsWith("Выбрать ") }
        assertTrue("The first coin is under the search", coins.first().bounds.top >= search.bounds.bottom)
        assertTrue("«Добавить монету» is under the coins", coins.all { it.bounds.bottom <= add.bounds.top })
        val bottom = IntArray(2).also(page::getLocationOnScreen)[1] + page.height
        assertTrue("«Добавить монету» is whole, at the bottom", add.bounds.bottom <= bottom)
        assertTrue(bottom - add.bounds.bottom < add.bounds.height())
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-all.png`. */
        const val FOLDER = "coin-choice"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        val SCENES = listOf(
            Scene("all"),
            Scene("found", words = "t"),
            Scene("none", words = "pepe"),
            // As a new purchase opens it: «Добавить другой актив» under «Добавить монету».
            Scene("other", other = true),
        )
    }
}
