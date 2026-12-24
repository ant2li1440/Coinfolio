package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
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
 * The row of the tabs «Активы» and «Биржи» on the home page, whole and pixel for pixel as the screen shows it: with
 * «Активы» chosen, and the search and sort buttons of the coins by it, and with «Биржи» chosen, and no button; in the
 * light and dark themes and in English, and with larger and the largest system type. Each is recorded in
 * assets-heading/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class AssetsHeadingLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    private val model = PortfolioViewModel(SavedStateHandle(), AppContainer.of(activity).settings)

    /** The home page: the row asks it only which list is shown, until a tab or a button is tapped. */
    private fun page(kit: ViewKit) = HomePage(activity, kit, object : HomePage.Host {
        override fun summary() = error("not asked")
        override fun others() = error("not asked")
        override fun model() = model
        override fun rows() = error("not asked")
        override fun ledgerReady() = true
        override fun hasRecords() = true
        override fun amountsHidden() = false
        override fun question() = error("not asked")
        override fun list() = null
        override fun padding() = Rect()
        override fun warmAnalytics() = Unit
        override fun addresses() = error("not asked")
        override fun openExchange(exchange: String) = Unit
        override fun openExchangeSettings() = Unit
        override fun refreshExchanges() = Unit
        override fun render() = Unit
    })

    /** Runs what is due, with the clock moved on so the page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Draws the row on the page of [palette] and returns it, as the screen shows it. */
    private fun show(palette: AuroraTheme.Palette): Bitmap {
        val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }.apply { setPalette(palette) }
        val density = activity.resources.displayMetrics.density
        val side = (SIDE_DP * density).toInt()
        // The row, drawn as the page draws it.
        val column = partsView(activity, partsOf { page(kit).addHeading(it) }, Rect(side, 0, side, 0))
        column.setBackgroundColor(palette.background)
        activity.setContentView(column)
        settle()
        // The row, under the space over it.
        val row = partBounds(column).single().under(ROW_TOP_DP, density)
        val screen = drawn(activity.window.decorView)
        assertTrue("The row is on screen", row.top >= 0 && row.bottom <= screen.height)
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

    /**
     * Draws the row in each of [runs] and holds it against its recorded picture, named after [type] and the run; with
     * «Биржи» chosen when [exchanges].
     */
    private fun assertDrawnAsRecorded(
        runs: List<Pair<String, Boolean>>,
        type: String = "",
        exchanges: Boolean = false,
    ) {
        model.exchangesShown = exchanges
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in runs) {
            AppLanguage.use(english)
            val name = "$type$theme-${if (english) "en" else "ru"}"
            val drawn = show(if (theme == "dark") AuroraTheme.dark() else AuroraTheme.light())
            out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
            val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
                ?.use { BitmapFactory.decodeStream(it) }
            if (recorded == null) {
                wrong += "$name: not recorded"
                continue
            }
            if (DrawnPictures.keepIfDifferent("AssetsHeadingLookTest-$name", recorded, drawn) != null) {
                wrong += "$name: drawn differently"
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to assets-heading/.
        assertEquals("Not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyLookIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS)

    @Test fun withTheExchangesChosenEveryLookIsDrawnAsRecorded() =
        assertDrawnAsRecorded(RUNS, "exchanges-", exchanges = true)

    @Config(fontScale = LARGER_TYPE)
    @Test
    fun largerTypeIsDrawnAsRecorded() = assertDrawnAsRecorded(listOf("light" to false), "type-130-")

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE)
    @Test
    fun largestTypeOnAndroid14IsDrawnAsRecorded() =
        assertDrawnAsRecorded(listOf("light" to false, "light" to true), "type-200-android-14-")

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE)
    @Test
    fun largestTypeWithTheExchangesChosenIsDrawnAsRecorded() =
        assertDrawnAsRecorded(listOf("light" to false, "light" to true), "type-200-exchanges-", exchanges = true)

    private companion object {
        /** Where the pictures are recorded: one for each look and language, as `light-ru.png`. */
        const val FOLDER = "assets-heading"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val SIDE_DP = 16

        /** The row is 12dp under what is over it on the page. */
        const val ROW_TOP_DP = 12

        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
    }
}
