package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.domain.Portfolio
import com.google.firebase.FirebaseApp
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The note «Что произошло сегодня» and «Анализ портфеля» show in place of their figures, in the real MainActivity,
 * pixel for pixel as the screen shows it (the note and what follows it in the column): while the portfolio loads,
 * while the amounts are hidden (the analysis only) and when the portfolio cannot be counted (on «Сегодня» also with
 * the amounts hidden, which mutes the error); in the light and dark themes and in English. Each state is recorded in
 * notes/, so the note can be drawn another way (by Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class InsightsNotesLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()

    /**
     * A page in a state: what is [set] before it is drawn, and whether a purchase the portfolio cannot count is
     * among the purchases ([broken]); [note] is what the page shows.
     */
    private class Scene(
        val name: String,
        val section: String,
        val note: String,
        val set: Map<String, Any?> = emptyMap(),
        val broken: Boolean = false,
    )

    /** The app in [theme] and in English or Russian, signed in with the fixture's portfolio. */
    private fun start(theme: String, english: Boolean) {
        controller?.pause()?.stop()?.destroy()
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        I18n.use(english)
        AuroraTheme.setMode(app, theme)
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller!!.get()
        fixture.seed()
    }

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        I18n.use(false)
    }

    /**
     * Draws the page of [scene] and returns its note with what follows it in the column (the sync line), as the
     * screen shows them.
     */
    @Suppress("UNCHECKED_CAST")
    private fun show(scene: Scene): Bitmap {
        for ((name, value) in CLEAR + scene.set) fixture.set(name, value)
        val purchases = fixture.get("purchases") as MutableList<Portfolio.Purchase>
        purchases.removeAll { it.id == BROKEN.id }
        if (scene.broken) purchases.add(BROKEN)
        fixture.set("calculatedAnalytics", null)
        fixture.set("selectedCoinId", null)
        fixture.set("assetHistoryCoin", null)
        fixture.set("selectedSection", scene.section)
        fixture.invoke("render")
        settle()
        val content = fixture.get("content") as LinearLayout
        val note = I18n.tr(scene.note)
        val first = (0 until content.childCount).map(content::getChildAt)
            .firstOrNull { child -> UiNodes.texts(child).any { it.value == note } }
        assertTrue("${scene.name}: «$note» on the page", first != null)
        // To the end of the column's last child: a short page's column is stretched to the screen below it.
        val height = content.getChildAt(content.childCount - 1).bottom - first!!.top
        first.requestRectangleOnScreen(Rect(0, 0, first.width, height), true)
        settle()
        val screen = drawn(fixture.activity.window.decorView)
        val at = IntArray(2).also { first.getLocationOnScreen(it) }
        assertTrue("${scene.name}: the note is on screen", at[1] >= 0 && at[1] + height <= screen.height)
        return Bitmap.createBitmap(screen, at[0], at[1], first.width, height)
    }

    /** Runs what is due, with the clock moved on so a page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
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
    private fun compare(name: String, scene: Scene, out: File?): String? {
        val drawn = show(scene)
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("InsightsNotesLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyNoteIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            start(theme, english)
            for (scene in SCENES) {
                val name = "$theme-${if (english) "en" else "ru"}-${scene.name.replace(' ', '-')}"
                compare(name, scene, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to notes/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-today-loading.png`. */
        const val FOLDER = "notes"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        /** A purchase of a coin whose id the portfolio does not accept, so its figures cannot be counted. */
        val BROKEN = Portfolio.Purchase("broken", "Not A Coin", 1.0, 1.0, "2026-01-01", 1.0)

        /** The portfolio as the fixture leaves it: loaded, the amounts shown. */
        val CLEAR = mapOf<String, Any?>("purchasesLoaded" to true, "balancesHidden" to false)

        const val LOADING = "Загружаем портфель…"
        const val HIDDEN = "Суммы скрыты. Откройте их, чтобы увидеть анализ."

        /** Why the portfolio with [BROKEN] cannot be counted. */
        const val ERROR = "Укажите корректный идентификатор CoinGecko."

        val SCENES = listOf(
            Scene("today loading", "today", LOADING, mapOf("purchasesLoaded" to false)),
            Scene("today error", "today", ERROR, broken = true),
            Scene("today error hidden", "today", ERROR, mapOf("balancesHidden" to true), broken = true),
            Scene("analysis loading", "insights", LOADING, mapOf("purchasesLoaded" to false)),
            Scene("analysis hidden", "insights", HIDDEN, mapOf("balancesHidden" to true)),
            Scene("analysis error", "insights", ERROR, broken = true),
        )
    }
}
