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
import com.coinfolio.portfolio.ui.analytics.AnalyticsPlace
import com.coinfolio.portfolio.ui.analytics.AnalyticsState
import com.coinfolio.portfolio.ui.analytics.HeldPlaces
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
 * «Где лежит» of «Аналитика», pixel for pixel as the screen shows it: the records and two exchanges (the bar of the
 * whole in three parts, each place with its value and share, and the portfolio's value under them), in the light and
 * dark themes and in English; a portfolio all on two exchanges; and the records with all five exchanges, one of them
 * worth too little to be a part of the bar by its share and still seen. The first is recorded with the system's type
 * at 200% too. Recorded in places/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class PlacesLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()

    /** Where a portfolio's value is held, and the looks it is recorded in («light-ru»). */
    private class Scene(val name: String, val places: List<AnalyticsPlace>, val looks: List<String>)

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

    /** The places of [scene] on a page of [palette], between the page's sides, as the screen shows it. */
    private fun show(scene: Scene, palette: AuroraTheme.Palette): Bitmap {
        val worth = scene.places.sumOf { it.value }
        val state = AnalyticsState(false, worth, worth, 0.0, emptyList(), emptyList(), places = scene.places)
        val view = ComposeView(activity).apply {
            setContent {
                Column(Modifier.fillMaxWidth().background(Color(palette.background)).padding(horizontal = SIDE_DP.dp)) {
                    HeldPlaces(state, palette)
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
        val kept = DrawnPictures.keepIfDifferent("PlacesLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    /** The [scenes] in each of their looks, held against their pictures; [prefix] comes before a picture's name. */
    private fun wrong(scenes: List<Scene>, prefix: String = ""): List<String> {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for (scene in scenes) for (look in scene.looks) {
            AppLanguage.use(look.endsWith("-en"))
            val palette = if (look.startsWith("dark")) AuroraTheme.dark() else AuroraTheme.light()
            compare("$prefix$look-${scene.name}", scene, palette, out)?.let { wrong += it }
        }
        return wrong
    }

    @Test fun thePlacesAreDrawnAsRecorded() {
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to places/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong(SCENES))
    }

    /** With the system's type at 200% a place's name and its amounts share the line and stay whole. */
    @Config(fontScale = LARGEST_TYPE)
    @Test
    fun atTheLargestTypeThePlacesAreDrawnAsRecorded() {
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong(SCENES.take(1), "large-"))
    }

    /** The app's language is the tests' own again. */
    @After fun russian() = AppLanguage.use(false)

    private companion object {
        /** Where the pictures are recorded: one for each state and look, as `light-ru-three.png`. */
        const val FOLDER = "places"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val SIDE_DP = 16

        /** The largest type Android's settings offer. */
        const val LARGEST_TYPE = 2f

        /** [worth], each with the share it is of them all. */
        fun places(vararg worth: Pair<String?, Double>): List<AnalyticsPlace> {
            val total = worth.sumOf { it.second }
            return worth.map { (name, value) -> AnalyticsPlace(name, value, HUNDRED * value / total) }
        }

        const val HUNDRED = 100.0

        val SCENES = listOf(
            Scene(
                "three",
                places(null to 60_000.0, "Binance" to 50_902.5, "OKX" to 10_005.0),
                listOf("light-ru", "dark-ru", "light-en"),
            ),
            Scene("exchanges", places("Binance" to 50_902.5, "OKX" to 10_005.0), listOf("light-ru")),
            Scene(
                "all",
                places(
                    "Coinbase" to 1_250_000.0, null to 820_400.55, "Binance" to 310_000.0, "Kraken" to 96_000.0,
                    "Bybit" to 41_300.0, "OKX" to 120.0,
                ),
                listOf("dark-ru"),
            ),
        )
    }
}
