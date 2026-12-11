package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.kit.PAGE_TAG
import com.google.firebase.FirebaseApp
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import kotlin.math.min
import org.junit.After
import org.junit.Assert.assertEquals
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
 * The «Покупки» page in the real MainActivity, as the screen shows it, pixel for pixel: while the portfolio loads,
 * with no purchases, with the fixture's seven (the button «Добавить покупку» under the rows), with thirteen (the
 * button above them) and with the amounts hidden; in the light and dark themes and in English. Each state is
 * recorded in purchases/, so the page can be drawn another way (by Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class PurchasesPageLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()

    /** The fixture's purchases, as seeded. */
    private var seeded: List<Portfolio.Purchase> = emptyList()

    /** A state of the page: whether the portfolio is [loaded], the amounts [hidden], and the purchases kept. */
    private class Scene(
        val name: String,
        val loaded: Boolean = true,
        val hidden: Boolean = false,
        val purchases: (List<Portfolio.Purchase>) -> List<Portfolio.Purchase> = { it },
    )

    /** The app in [theme] and in English or Russian, signed in with the fixture's portfolio. */
    private fun start(theme: String, english: Boolean) {
        controller?.pause()?.stop()?.destroy()
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(english)
        AuroraTheme.setMode(app, theme)
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller!!.get()
        fixture.seed()
        seeded = purchases().toList()
    }

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        AppLanguage.use(false)
    }

    @Suppress("UNCHECKED_CAST")
    private fun purchases() = fixture.get("purchases") as MutableList<Portfolio.Purchase>

    /** Draws «Покупки» in [scene]: the part of the screen the page's list takes. */
    private fun show(scene: Scene): Bitmap {
        val kept = scene.purchases(seeded)
        purchases().apply {
            clear()
            addAll(kept)
        }
        fixture.set("purchasesLoaded", scene.loaded)
        fixture.set("balancesHidden", scene.hidden)
        fixture.set("selectedCoinId", null)
        fixture.set("assetHistoryCoin", null)
        fixture.set("selectedSection", "purchases")
        fixture.invoke("render")
        settle()
        val list = fixture.get("pageView") as View
        val screen = drawn(fixture.activity.window.decorView)
        // The page's place in its view: the tabs under it are not the page's.
        val at = UiNodes.tagged(list, PAGE_TAG).single()
        return Bitmap.createBitmap(screen, at.left, at.top, at.width(), min(at.height(), screen.height - at.top))
    }

    /** Runs what is due, with the clock moved on so a page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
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
        val kept = DrawnPictures.keepIfDifferent("PurchasesPageLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyStateOfThePageIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            start(theme, english)
            for (scene in SCENES) {
                val name = "$theme-${if (english) "en" else "ru"}-${scene.name.replace(' ', '-')}"
                compare(name, scene, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to purchases/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-seven.png`. */
        const val FOLDER = "purchases"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        /** Six more purchases: with them the page has more than twelve and shows its button above the rows. */
        val MORE = listOf(
            Portfolio.Purchase("m1", "bitcoin", .05, 64100.0, "2026-05-02", 3205.0),
            Portfolio.Purchase("m2", "ethereum", 1.2, 3010.0, "2026-05-09", 3612.0),
            Portfolio.Purchase("m3", "solana", 12.0, 141.5, "2026-05-16", 1698.0),
            Portfolio.Purchase("m4", "chainlink", 40.0, 16.2, "2026-05-23", 648.0),
            Portfolio.Purchase("m5", "the-open-network", 120.0, 5.1, "2026-05-30", 612.0),
            Portfolio.Purchase("m6", "bitcoin", .01, 66900.0, "2026-06-06", 669.0),
        )

        val SCENES = listOf(
            Scene("loading", loaded = false),
            Scene("empty") { emptyList() },
            Scene("seven"),
            Scene("thirteen") { it + MORE },
            Scene("hidden amounts", hidden = true),
        )
    }
}
