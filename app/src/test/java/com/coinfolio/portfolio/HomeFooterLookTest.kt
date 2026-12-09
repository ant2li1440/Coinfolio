package com.coinfolio.portfolio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.domain.Portfolio
import com.google.firebase.FirebaseApp
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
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
 * The sections under the coins on the home page, «Проданные монеты» and «Биржи», in the real MainActivity, whole
 * and pixel for pixel as the screen shows them: the sold coins folded and opened, with the amounts hidden, and an
 * exchange whose balances were not loaded yet; and under a long portfolio's list (more than twelve coins), scrolled
 * to its end, where the sections are the list's last item, with the page's margins at their sides and 12dp below.
 * In the light and dark themes and in English. Each is recorded in home-footer/, so the sections can be drawn
 * another way (by Compose) and shown to look the same.
 *
 * The window is in touch mode, as on a phone in a hand (see HomeFooterTest): a long list scrolled to its end stays
 * there when the window is laid out again to be drawn.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class HomeFooterLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()
    private val zone: TimeZone = TimeZone.getDefault()

    /**
     * A state of the sections: sold coins [opened] or not, amounts [hidden], the exchange's balances [loaded]; under
     * a [long] portfolio's list or on the page.
     */
    private class Scene(
        val name: String,
        val opened: Boolean,
        val hidden: Boolean = false,
        val loaded: Boolean = true,
        val long: Boolean = false,
    )

    /** The time of the exchange's balances is shown in the phone's zone: the same zone in every run. */
    @Before fun zone() = TimeZone.setDefault(TimeZone.getTimeZone("UTC"))

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        I18n.use(false)
        TimeZone.setDefault(zone)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    /** The app in [theme] and in English or Russian, signed in with the fixture's portfolio (a coin sold out). */
    private fun start(theme: String, english: Boolean) {
        controller?.pause()?.stop()?.destroy()
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        I18n.use(english)
        AuroraTheme.setMode(app, theme)
        OfflineQuotes.install(app)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller!!.get()
        fixture.seed()
    }

    /** Binance's last balances, taken at a fixed time; or none yet. */
    private fun balances(loaded: Boolean) {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences(EXCHANGES, Context.MODE_PRIVATE)
        if (!loaded) {
            prefs.edit().remove("snapshot/binance").commit()
            return
        }
        val balances = JSONArray()
            .put(JSONObject().put("asset", "BTC").put("quantity", .31).put("price", 68400))
            .put(JSONObject().put("asset", "USDT").put("quantity", 1250.4).put("price", 1))
        prefs.edit().putString("snapshot/binance", JSONObject().put("at", AT).put("balances", balances).toString())
            .commit()
    }

    /** Runs what is due, with the clock moved on so a page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * The innermost view that shows [text]: a text view, or the Compose view that draws it. A view inside a Compose
     * view is looked at first, so a list that holds the sections as one of its items is not taken for them.
     */
    private fun holding(view: View, text: String?): View? =
        (view as? ViewGroup)?.let { group ->
            (0 until group.childCount).firstNotNullOfOrNull { holding(group.getChildAt(it), text) }
        } ?: view.takeIf { it is TextView || it is ComposeView }
            ?.takeIf { UiNodes.texts(it).any { node -> node.value == text } }

    /**
     * Ten more coins, once: with the fixture's seven, the home page lists them in a list of rows. The portfolio's
     * figures, worked out for the scenes before, are worked out again.
     */
    private fun longer() {
        @Suppress("UNCHECKED_CAST")
        val buys = fixture.get("purchases") as MutableList<Portfolio.Purchase>
        if (buys.any { it.id == "m0" }) return
        for ((i, coin) in MORE.withIndex()) buys += Portfolio.Purchase("m$i", coin, 1.0, 10.0, "2026-01-05", 10.0)
        fixture.invoke("forgetFigures")
    }

    /** The list on screen now: a page drawn anew has a new one. */
    private fun list() = fixture.get("rowsList") as RowsList

    /** The sections on the page, under the coins, brought on screen. */
    private fun onThePage(scene: Scene, title: String): View {
        val content = fixture.get("content") as ViewGroup
        var footer = holding(content, title) ?: error("${scene.name}: «$title» is not on the page")
        while (footer.parent !== content) footer = footer.parent as View
        footer.requestRectangleOnScreen(Rect(0, 0, footer.width, footer.height), true)
        settle()
        return footer
    }

    /**
     * The sections under a long portfolio's list: the list scrolled to its end, so they are whole at its bottom.
     * The list's scrollbar, drawn over its right edge while it scrolls and fading after, is not drawn: it is not part
     * of the sections, and whether it shows depends on how long ago the list moved.
     */
    private fun underTheList(scene: Scene, title: String): View {
        list().view().isVerticalScrollBarEnabled = false
        var steps = 0
        while (list().lastShown() < list().count() - 1 && steps++ < SCROLL_STEPS) {
            list().scrollBy(list().view().height)
            settle()
        }
        list().scrollBy(list().view().height)
        settle()
        val list = list().view()
        val footer = holding(list, title) ?: error("${scene.name}: «$title» is not under the list")
        assertNotSame("${scene.name}: the sections, not the whole list", list, footer)
        return footer
    }

    /** The home page of [scene]; returns its sections under the coins, as the screen shows them. */
    private fun show(scene: Scene): Bitmap {
        if (scene.long) longer()
        balances(scene.loaded)
        (fixture.invoke("others") as OtherAssetsScreen).setClosedExpanded(scene.opened)
        fixture.set("balancesHidden", scene.hidden)
        fixture.set("selectedSection", "portfolio")
        fixture.set("selectedCoinId", null)
        fixture.invoke("render")
        settle()
        val title = I18n.tr("Проданные монеты") ?: "Проданные монеты"
        val footer = if (scene.long) underTheList(scene, title) else onThePage(scene, title)
        val screen = drawn(fixture.activity.window.decorView)
        val at = IntArray(2).also { footer.getLocationOnScreen(it) }
        assertTrue("${scene.name}: the sections are on screen", at[1] >= 0 && at[1] + footer.height <= screen.height)
        return Bitmap.createBitmap(screen, at[0], at[1], footer.width, footer.height)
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
        val kept = DrawnPictures.keepIfDifferent("HomeFooterLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyStateIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            start(theme, english)
            for (scene in SCENES) {
                val name = "$theme-${if (english) "en" else "ru"}-${scene.name.replace(' ', '-')}"
                compare(name, scene, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to home-footer/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-opened.png`. */
        const val FOLDER = "home-footer"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L
        const val SCROLL_STEPS = 20

        const val EXCHANGES = "coinfolio_exchanges_v1"

        /** When Binance's balances were taken: 14:05 UTC. */
        const val AT = 1_770_041_100_000L

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        val SCENES = listOf(
            Scene("folded", opened = false),
            Scene("opened", opened = true),
            Scene("hidden", opened = true, hidden = true),
            Scene("not loaded", opened = false, loaded = false),
            // Last: the coins added for them stay until the next run.
            Scene("long folded", opened = false, long = true),
            Scene("long opened", opened = true, long = true),
        )

        /** Ten more coins: with the fixture's seven, the home page lists them in a list of rows. */
        val MORE = listOf(
            "tether", "binancecoin", "ripple", "usd-coin", "cardano",
            "tron", "avalanche-2", "polkadot", "sui", "litecoin",
        )
    }
}
