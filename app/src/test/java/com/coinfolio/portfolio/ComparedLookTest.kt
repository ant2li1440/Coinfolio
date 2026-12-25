package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.ui.analytics.AnalyticsBenchmark
import com.coinfolio.portfolio.ui.analytics.AnalyticsState
import com.coinfolio.portfolio.ui.analytics.Compared
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * «Сравнение с BTC и ETH» of «Аналитика» where results are losses, pixel for pixel as the screen shows it: a
 * portfolio ahead of Bitcoin, with Ethereum at a loss (bars on both sides of the zero line, each «меньше портфеля»,
 * and the line under them that owns up to a carried price), and all three at a loss (the bars from the right edge
 * leftwards). In the light and dark themes, recorded in compared/. The page's own pictures (AnalyticsPageLookTest)
 * have the gains, in English too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class ComparedLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()

    /** The portfolio's result ([own]) and what the same money made in the two coins; Ethereum's may be [estimated]. */
    private class Scene(
        val name: String,
        val own: Double,
        val bitcoin: Double,
        val ethereum: Double,
        val estimated: Boolean = false,
    )

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The comparison of [scene] on a page of [palette], between the page's sides, as the screen shows it. */
    private fun show(scene: Scene, palette: AuroraTheme.Palette): Bitmap {
        val compared = listOf(
            AnalyticsBenchmark("bitcoin", scene.bitcoin, false),
            AnalyticsBenchmark("ethereum", scene.ethereum, scene.estimated),
        )
        val state = AnalyticsState(false, PAID, PAID + scene.own, scene.own, emptyList(), emptyList(),
            benchmarks = compared)
        val view = ComposeView(activity).apply {
            setContent {
                Column(Modifier.fillMaxWidth().background(Color(palette.background)).padding(horizontal = SIDE_DP.dp)) {
                    Compared(state, palette)
                }
            }
        }
        val wrap = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        activity.setContentView(view, wrap)
        settle()
        val screen = drawn(activity.window.decorView)
        val place = IntArray(2).also(view::getLocationInWindow)
        return Bitmap.createBitmap(screen, place[0], place[1], view.width, view.height)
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
        val kept = DrawnPictures.keepIfDifferent("ComparedLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun lossesAreDrawnAsRecorded() {
        AppLanguage.use(false)
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for (theme in listOf("light", "dark")) {
            val palette = if (theme == "dark") AuroraTheme.dark() else AuroraTheme.light()
            for (scene in SCENES) compare("$theme-ru-${scene.name}", scene, palette, out)?.let { wrong += it }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to compared/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each state and look, as `light-ru-ahead.png`. */
        const val FOLDER = "compared"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val SIDE_DP = 16

        /** The money put into the portfolio. */
        const val PAID = 30_000.0

        val SCENES = listOf(
            Scene("ahead", own = 9_000.0, bitcoin = 6_500.0, ethereum = -2_500.0, estimated = true),
            Scene("loss", own = -5_000.0, bitcoin = -1_200.0, ethereum = -9_000.0),
        )
    }
}
