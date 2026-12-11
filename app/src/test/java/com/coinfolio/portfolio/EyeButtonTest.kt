package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.kit.EyeLook
import com.coinfolio.portfolio.ui.kit.KitEye
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

/**
 * The eye that shows or hides every amount, as a screen reader and the screen see it: its label says
 * what a tap will do, a tap toggles, it is at least 48dp, and it is drawn exactly as recorded in
 * eye/eyes.png (open, hidden, compact open, compact hidden; one 48dp cell each), with the slash only
 * while amounts are hidden.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class EyeButtonTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private var taps = 0

    /** The labels are checked in Russian, whatever language an earlier test left. */
    @Before fun russian() = AppLanguage.use(false)

    /** Lets Compose finish what the test started, then closes the activity (see InsightsScreenTest). */
    @After fun close() {
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** The eye (KitEye) in a view of its own; [hidden] says whether amounts are hidden. */
    private fun eye(hidden: Boolean, compact: Boolean = false): View = ComposeView(activity).apply {
        setContent { KitEye(EyeLook(hidden, compact, kit.accent), motion::enabled) { taps++ } }
    }

    /** [eyes] side by side on screen, each in a 48dp square as every page places it. */
    private fun shown(vararg eyes: View): ViewGroup {
        val size = kit.dp(CELL_DP)
        val row = LinearLayout(activity)
        for (eye in eyes) row.addView(eye, LinearLayout.LayoutParams(size, size))
        activity.setContentView(FrameLayout(activity).apply { addView(row, FrameLayout.LayoutParams(-2, -2)) })
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        return row
    }

    @Test fun theLabelSaysWhatATapWillDo() {
        assertEquals(listOf("Скрыть все суммы"), UiNodes.all(shown(eye(false))).map { it.description })
        assertEquals(listOf("Показать все суммы"), UiNodes.all(shown(eye(true))).map { it.description })
    }

    @Test fun aTapRunsTheToggleAndTheWholeSquareIsTheButton() {
        val node = UiNodes.all(shown(eye(false))).single()
        assertTrue(node.click())
        assertTrue(node.click())
        assertEquals(2, taps)
        assertEquals(kit.dp(CELL_DP), node.bounds.width())
        assertEquals(kit.dp(CELL_DP), node.bounds.height())
    }

    @Test fun leftToItsOwnSizeTheEyeIs48dp() {
        val eye = eye(false)
        shown(eye)
        val unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        eye.measure(unspecified, unspecified)
        assertEquals(kit.dp(CELL_DP), eye.measuredWidth)
        assertEquals(kit.dp(CELL_DP), eye.measuredHeight)
    }

    /** The four eyes of NAMES in a row, drawn as the screen draws them. */
    private fun sheet(): Bitmap {
        val row = shown(eye(false), eye(true), eye(false, compact = true), eye(true, compact = true))
        val cell = kit.dp(CELL_DP)
        row.measure(
            View.MeasureSpec.makeMeasureSpec(cell * NAMES.size, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(cell, View.MeasureSpec.EXACTLY),
        )
        row.layout(0, 0, cell * NAMES.size, cell)
        return Bitmap.createBitmap(cell * NAMES.size, cell, Bitmap.Config.ARGB_8888).also { row.draw(Canvas(it)) }
    }

    private fun pixels(bitmap: Bitmap) = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    @Test fun eachEyeIsDrawnAsRecorded() {
        val drawn = sheet()
        System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let { dir ->
            FileOutputStream(File(dir, "eyes.png")).use { drawn.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val stream = javaClass.classLoader!!.getResourceAsStream(RECORDED)
        assertNotNull("$RECORDED is missing: run with SCREENS_OUT=<dir> and copy eyes.png", stream)
        val recorded = stream.use { BitmapFactory.decodeStream(it) }
        DrawnPictures.keepIfDifferent("EyeButtonTest", recorded, drawn)
        assertEquals(recorded.width, drawn.width)
        assertEquals(recorded.height, drawn.height)
        val expected = pixels(recorded)
        val actual = pixels(drawn)
        val cell = drawn.width / NAMES.size
        val wrong = NAMES.indices.filter { index ->
            (0 until cell).any { y ->
                (index * cell until index * cell + cell).any { x ->
                    expected[y * drawn.width + x] != actual[y * drawn.width + x]
                }
            }
        }.map { NAMES[it] }
        assertEquals("Eyes drawn differently", emptyList<String>(), wrong)
    }

    @Test fun theEyeIsInTheAccentColourAndOnlyTheHiddenOneIsSlashed() {
        val drawn = sheet()
        val cell = drawn.width / NAMES.size
        val ink = NAMES.indices.map { index ->
            var solid = 0
            for (y in 0 until cell) for (x in index * cell until index * cell + cell) {
                val pixel = drawn.getPixel(x, y)
                // Smoothed edges are partly transparent; the solid middle of a stroke is the colour.
                if (pixel ushr ALPHA_SHIFT != OPAQUE) continue
                solid++
                val off = intArrayOf(16, 8, 0).maxOf { abs((pixel shr it and BYTE) - (kit.accent shr it and BYTE)) }
                assertTrue("${NAMES[index]} is in the accent: ${Integer.toHexString(pixel)}", off <= BLEND_STEP)
            }
            solid
        }
        assertTrue("Every eye is drawn: $ink", ink.all { it > MIN_INK })
        assertTrue("The slash adds ink to the hidden eye: $ink", ink[1] > ink[0] && ink[3] > ink[2])
        assertTrue("The compact eye is smaller: $ink", ink[2] < ink[0])
    }

    private companion object {
        const val RECORDED = "eye/eyes.png"
        const val CELL_DP = 48
        const val ALPHA_SHIFT = 24
        const val OPAQUE = 0xff
        const val BYTE = 0xff
        const val BLEND_STEP = 2
        const val MIN_INK = 40
        val NAMES = listOf("open", "hidden", "compact open", "compact hidden")
    }
}
