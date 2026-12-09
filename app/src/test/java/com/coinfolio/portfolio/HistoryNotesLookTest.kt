package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.google.firebase.FirebaseApp
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.function.LongSupplier
import kotlinx.coroutines.test.StandardTestDispatcher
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
 * The notes of the history panel and page in the real MainActivity, pixel for pixel as the screen shows them: in
 * place of the chart while the amounts are hidden, while the portfolio loads, while the chart is calculated and when
 * it cannot be; and under the chart when the history on the device is damaged (the portfolio's, also with the
 * amounts hidden, which mutes the error, and a coin's), each with the way to start it again. In the light and dark
 * themes and in English. Each state is recorded in history/, so the notes can be drawn another way (by Compose) and
 * shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class HistoryNotesLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()

    /** How the charts are calculated in this activity, so a scene that holds the calculation can give it back. */
    private lateinit var calculation: Any

    /**
     * What goes wrong in a scene: nothing, the history on the device is [DAMAGED], the chart's calculation
     * [FAILED] (it answered with no chart, as when it throws) or is [HELD] so it never answers.
     */
    private enum class Trouble { NONE, DAMAGED, FAILED, HELD }

    /**
     * A history page in a state: what is [set] before it is drawn, the coin whose history it is ([coin], null for
     * the portfolio's) and what goes wrong ([trouble]: a damaged history is the coin's when there is a coin).
     * [note] is what the page shows (with the button under it when the history is damaged).
     */
    private class Scene(
        val name: String,
        val note: String,
        val set: Map<String, Any?> = emptyMap(),
        val coin: String? = null,
        val trouble: Trouble = Trouble.NONE,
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
        // The charts are calculated anew each hour: with their clock held, a new hour does not recalculate them.
        val now = System.currentTimeMillis()
        fixture.set("chartClock", LongSupplier { now })
        calculation = fixture.get("reconstructionWork")
        // The coin's history is read from the disk before a scene marks it damaged, so the read cannot undo that.
        recorder().forAsset(COIN)
        diskRead()
    }

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        I18n.use(false)
    }

    private fun recorder() = fixture.invoke("recorder") as BalanceRecorder

    private fun charts() = fixture.invoke("history") as HistoryCharts

    /** Waits until what was read from the disk has arrived: the disk works one task at a time, in order. */
    private fun diskRead() {
        val app = AppContainer.of(fixture.activity)
        var done = false
        app.historyDisk.submit(app.scope, { 0 }) { done = true }
        waitFor { done }
    }

    /**
     * Runs the main thread until [ready], in real time: the history is read and calculated off it, and the page
     * is drawn again a moment after the calculation answers (so the main thread's clock moves on too).
     */
    private fun waitFor(ready: () -> Boolean) {
        var waited = 0
        while (!ready() && waited++ < WAIT_STEPS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(WAIT_MS))
            Thread.sleep(WAIT_MS)
        }
        assertTrue("Ready in time", ready())
    }

    /**
     * The view that shows [text]: a text view, or the Compose view that draws it (alone, or with more: the history
     * panel).
     */
    private fun holding(view: View, text: String?): View? = when (view) {
        is TextView, is AbstractComposeView -> view.takeIf { UiNodes.texts(it).any { node -> node.value == text } }
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { holding(view.getChildAt(it), text) }
        else -> null
    }

    /** The page of [scene] drawn once its chart is calculated (or while it is, with the calculation held). */
    @Suppress("UNCHECKED_CAST")
    private fun draw(scene: Scene) {
        for ((name, value) in CLEAR + scene.set) fixture.set(name, value)
        val damage = if (scene.trouble == Trouble.DAMAGED) DAMAGE else null
        fixture.set("historyWarning", if (scene.coin == null) damage else null)
        recorder().forAsset(COIN)!!.warning = if (scene.coin != null) damage else null
        val held = scene.trouble == Trouble.HELD
        fixture.set("reconstructionWork", if (held) SerialWork(StandardTestDispatcher()) else calculation)
        fixture.set("calculatedAnalytics", null)
        charts().invalidate()
        fixture.set("selectedCoinId", null)
        fixture.set("assetHistoryCoin", scene.coin)
        fixture.set("selectedSection", "history")
        fixture.invoke("render")
        settle()
        if (!held) {
            // The chart is calculated off the main thread, then the page is drawn again with it.
            waitFor { holding(fixture.get("content") as View, I18n.tr(PREPARING)) == null }
            settle()
        }
        if (scene.trouble == Trouble.FAILED) {
            // A calculation that throws answers with no frames: the chart prepared above is emptied so.
            val ready = (fixture.get("readyCharts") as Map<String, Any>).getValue("portfolio")
            val frames = ready.javaClass.getDeclaredField("frames").apply { isAccessible = true }
            (frames.get(ready) as MutableMap<String, Any>).clear()
            fixture.invoke("render")
            settle()
        }
    }

    /** Draws [scene] and returns its note (with its button), as the screen shows it. */
    private fun show(scene: Scene): Bitmap {
        draw(scene)
        val note = I18n.tr(scene.note)
        val panel = holding(fixture.get("content") as View, note)
        assertTrue("${scene.name}: «$note» in the history panel", panel is HistoryPanel)
        panel as HistoryPanel
        val top = lineTop(panel, note)
        // A note in place of the chart goes down to the page's own lines (the quotes' status) that end the panel; the
        // warning of a damaged history, the first of those lines, down to its button (the space under it is not its).
        val lines = panel.after.first()
        val end = if (scene.trouble == Trouble.DAMAGED) panel.controlsOf(lines).last().bottom else lines.place!!.top
        val height = end - top
        panel.requestRectangleOnScreen(Rect(0, top, panel.width, top + height), true)
        settle()
        val screen = drawn(fixture.activity.window.decorView)
        val at = IntArray(2).also { panel.getLocationOnScreen(it) }
        assertTrue("${scene.name}: the note is on screen", at[1] + top >= 0 && at[1] + top + height <= screen.height)
        // Within the card the panel is drawn in, if it has one: the edges and spacing of the card are not the lines'.
        val inside = panel.inside!!
        return Bitmap.createBitmap(screen, at[0] + inside.left, at[1] + top, inside.width(), height)
    }

    /** Where the line of [note] starts in [panel]: its spacing (KitSpaced) above its text. */
    private fun lineTop(panel: View, note: String?): Int {
        val at = IntArray(2).also { panel.getLocationOnScreen(it) }
        val spacing = Math.round(SPACING_DP * panel.resources.displayMetrics.density)
        return UiNodes.texts(panel).first { it.value == note }.bounds.top - at[1] - spacing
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
        val kept = DrawnPictures.keepIfDifferent("HistoryNotesLookTest-$name", recorded, drawn)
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
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to history/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-hidden.png`. */
        const val FOLDER = "history"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L
        const val WAIT_STEPS = 1000
        const val WAIT_MS = 10L

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        const val COIN = "bitcoin"
        const val DAMAGE = "the file could not be read"

        /** The portfolio as the fixture leaves it: loaded, the amounts shown. */
        val CLEAR = mapOf<String, Any?>("purchasesLoaded" to true, "balancesHidden" to false)

        const val PREPARING = "Подготавливаем историю…"

        /** A note (KitSpaced) has this much space over and under its text. */
        const val SPACING_DP = 5

        val SCENES = listOf(
            Scene("hidden", "История скрыта", mapOf("balancesHidden" to true)),
            Scene("loading", "Загружаем портфель…", mapOf("purchasesLoaded" to false)),
            Scene("preparing", PREPARING, trouble = Trouble.HELD),
            Scene("failed", "Не удалось рассчитать историю", trouble = Trouble.FAILED),
            Scene(
                "damaged",
                "Ошибка локальной истории. Запись приостановлена.",
                trouble = Trouble.DAMAGED,
            ),
            Scene(
                "damaged hidden",
                "Ошибка локальной истории. Запись приостановлена.",
                mapOf("balancesHidden" to true),
                trouble = Trouble.DAMAGED,
            ),
            Scene(
                "coin damaged",
                "Ошибка истории актива. Запись приостановлена.",
                coin = COIN,
                trouble = Trouble.DAMAGED,
            ),
        )
    }
}
