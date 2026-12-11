package com.coinfolio.portfolio

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.function.BooleanSupplier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The row «Другие активы» on the home page, whole and pixel for pixel as the screen shows it: with no assets
 * (it offers to add one), with two assets and their total, with the amounts hidden, and with an asset whose
 * currency's rate is not loaded. In the light and dark themes and in English, and with the system's type made
 * larger. Each is recorded in other-entry/, so the row can be drawn another way (by Compose) and shown to look the
 * same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class OtherAssetsEntryLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))

    private var hidden = false
    private var assets = listOf<Portfolio.OtherAsset>()

    /** A state of the row: the other assets and whether the amounts are hidden. */
    private class Scene(val name: String, val assets: List<Portfolio.OtherAsset>, val hidden: Boolean = false)

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        AppLanguage.use(false)
        Formats.rates = emptyMap()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** «Другие активы» with [assets]; only its home row is drawn here. */
    private fun screen(kit: ViewKit) = OtherAssetsScreen(activity, kit, motion, object : OtherAssetsScreen.Host {
        override fun amountsHidden() = hidden
        override fun ledgerReady() = true
        override fun otherAssets() = assets
        override fun snapshot(): PortfolioAnalytics.Snapshot? = null
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun openOperations(coin: String) = Unit
        override fun openOtherAssets() = Unit
        override fun render() = Unit
        override fun canEdit() = true
        override fun session() = BooleanSupplier { true }
        override fun save(asset: Portfolio.OtherAsset) = Unit
        override fun delete(id: String) = Unit
        override fun question(): KitDialog.Builder = KitDialog.Builder(activity) { false }
        override fun showForm(dialog: Dialog) = Unit
    })

    /** Runs what is due, with the clock moved on so the page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Draws the row of [scene] on the page of [palette] and returns it, as the screen shows it. */
    private fun show(scene: Scene, palette: AuroraTheme.Palette): Bitmap {
        hidden = scene.hidden
        assets = scene.assets
        Formats.currency = "USD"
        Formats.rates = emptyMap()
        val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { hidden }.apply { setPalette(palette) }
        val density = activity.resources.displayMetrics.density
        val side = (SIDE_DP * density).toInt()
        // The row, drawn as the page draws it.
        val page = partsView(activity, listOfNotNull(screen(kit).entry()), Rect(side, 0, side, 0))
        page.setBackgroundColor(palette.background)
        activity.setContentView(page)
        settle()
        // The row, under the space over it.
        val row = partBounds(page).single().under(ROW_TOP_DP, density)
        val screen = drawn(activity.window.decorView)
        assertTrue("${scene.name}: the row is on screen", row.top >= 0 && row.bottom <= screen.height)
        return Bitmap.createBitmap(screen, row.left, row.top, row.width(), row.height())
    }

    /** The whole window, drawn as it is on screen. */
    private fun drawn(root: View): Bitmap {
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, root.width, root.height)
        shadowOf(Looper.getMainLooper()).idle()
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    /** Draws [scene] and holds it against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, scene: Scene, palette: AuroraTheme.Palette, out: File?): String? {
        val drawn = show(scene, palette)
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("OtherAssetsEntryLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    private fun assertDrawnAsRecorded(runs: List<Pair<String, Boolean>>, type: String = "") {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in runs) {
            AppLanguage.use(english)
            val palette = if (theme == "dark") AuroraTheme.dark() else AuroraTheme.light()
            for (scene in SCENES) {
                val name = "$type$theme-${if (english) "en" else "ru"}-${scene.name.replace(' ', '-')}"
                compare(name, scene, palette, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to other-entry/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyStateIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS)

    @Config(fontScale = LARGER_TYPE)
    @Test
    fun largerTypeIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-130-")

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE)
    @Test
    fun largestTypeOnAndroid14IsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-200-android-14-")

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-empty.png`. */
        const val FOLDER = "other-entry"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val SIDE_DP = 16

        /** The row is 10dp under what is over it on the page. */
        const val ROW_TOP_DP = 10

        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        val TWO = listOf(
            Portfolio.OtherAsset("cash", "Наличные", 1500.0, "USD"),
            Portfolio.OtherAsset("box", "Сейф", 500.0, "USD"),
        )

        val SCENES = listOf(
            Scene("empty", emptyList()),
            Scene("two", TWO),
            Scene("hidden", TWO, hidden = true),
            // No rouble rate loaded: the total cannot be counted.
            Scene("no rate", TWO + Portfolio.OtherAsset("deposit", "Вклад", 100000.0, "RUB")),
        )
    }
}
