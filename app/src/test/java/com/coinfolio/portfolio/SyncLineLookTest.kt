package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.kit.PAGE_PART_TAG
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
 * The sync line under a page (here «Биржи») in the real MainActivity, pixel for pixel as the screen shows it once
 * scrolled into view (the line and the button after it): while saving, while the portfolio loads, after a read
 * error (with the amounts shown and hidden) and a write error, each with the way to «Аккаунт и синхронизация», and
 * once the saving ends while the page stays (the line changes, the page is not drawn again); in the light and dark
 * themes and in English. Each state is recorded in sync/, so the line can be drawn another way (by Compose) and
 * shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class SyncLineLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()

    /**
     * A state of the sync: what is [set] before the page is drawn, and what [then] changes while it stays (the
     * line is told, as the sync tells it).
     */
    private class Scene(val name: String, val set: Map<String, Any?>, val then: Map<String, Any?> = emptyMap())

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
     * Draws «Биржи» in [scene] and returns the sync line with the button under it (the last part of the page), as
     * the screen shows them once the page is scrolled as little as brings them into view (as a ScrollView did).
     */
    private fun show(scene: Scene): Bitmap {
        for ((name, value) in CLEAR + scene.set) fixture.set(name, value)
        fixture.set("selectedCoinId", null)
        fixture.set("assetHistoryCoin", null)
        fixture.set("selectedSection", "exchanges")
        fixture.invoke("render")
        settle()
        if (scene.then.isNotEmpty()) {
            for ((name, value) in scene.then) fixture.set(name, value)
            fixture.invoke("updateCloudStatus")
            settle()
        }
        val content = fixture.get("content") as LinearLayout
        val scroll = fixture.get("columnScroll") as ScrollState
        scroll.dispatchRawDelta((scroll.maxValue - content.paddingBottom - scroll.value).toFloat())
        settle()
        val root = fixture.activity.window.decorView
        val line = I18n.tr((fixture.invoke("sync") as LedgerSync).status(fixture.get("balancesHidden") as Boolean).line)
        val part = UiNodes.tagged(root, PAGE_PART_TAG).lastOrNull()
        val text = UiNodes.texts(root).firstOrNull { it.value == line }
        assertTrue("${scene.name}: «$line» under the page", part != null && text != null && part.contains(text.bounds))
        val screen = drawn(root)
        assertTrue("${scene.name}: the line is on screen", part!!.top >= 0 && part.bottom <= screen.height)
        return Bitmap.createBitmap(screen, part.left, part.top, part.width(), part.height())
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
        val kept = DrawnPictures.keepIfDifferent("SyncLineLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyStateOfTheLineIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            start(theme, english)
            for (scene in SCENES) {
                val name = "$theme-${if (english) "en" else "ru"}-${scene.name.replace(' ', '-')}"
                compare(name, scene, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to sync/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-saving.png`. */
        const val FOLDER = "sync"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        /** The sync as the fixture leaves it: loaded, nothing being written, no error. */
        val CLEAR = mapOf<String, Any?>(
            "pendingWrites" to false,
            "purchasesLoaded" to true,
            "purchasesError" to null,
            "cloudError" to null,
            "balancesHidden" to false,
        )

        val SCENES = listOf(
            Scene("saving", mapOf("pendingWrites" to true)),
            Scene("loading", mapOf("purchasesLoaded" to false)),
            Scene("read error", mapOf("purchasesError" to "Нет доступа к данным")),
            Scene("read error hidden", mapOf("purchasesError" to "Нет доступа к данным", "balancesHidden" to true)),
            Scene("write error", mapOf("cloudError" to "Нет доступа")),
            Scene("saved", mapOf("pendingWrites" to true), then = mapOf("pendingWrites" to false)),
        )
    }
}
