package com.coinfolio.portfolio

import android.app.KeyguardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.Exchanges
import com.google.firebase.FirebaseApp
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.time.LocalDate
import java.util.TimeZone
import java.util.function.LongSupplier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
 * Whole inner pages in the real MainActivity, as they are drawn: «Что произошло сегодня», «Анализ портфеля», «Биржи»,
 * «Другие активы», «Настройки», «Безопасность» and «Разделы» with the fixture's portfolio, with the amounts hidden and
 * while the portfolio loads, in the light and dark themes and in English, every pixel of the window as recorded in
 * pages/. A long page also keeps its place when it is drawn again and starts at its top when it is opened again. The
 * first pictures were recorded while the page was a column of Views, so the page could be drawn another way (as one
 * Compose view) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class PageLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()

    /** The time zone the tests found, given back when they end. */
    private val zone = TimeZone.getDefault()

    /** A page: its [section], its [title] and what is set before it is drawn. */
    private class Page(val section: String, val title: String)

    /** A state of the fixture's portfolio a page is drawn in. */
    private class Scene(val name: String, val prepare: ScreensVisualTest.() -> Unit)

    /** The app in [theme] and in English or Russian, signed in with the fixture's portfolio. */
    private fun start(theme: String, english: Boolean) {
        controller?.pause()?.stop()?.destroy()
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(english)
        AuroraTheme.setMode(app, theme)
        OfflineQuotes.install(app)
        // «Безопасность» offers the lock of the app on a phone with a screen lock of its own.
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
        // «Настройки» says the app's version («Coinfolio 3.2.2»): a fixed one, so a new version keeps the pictures.
        shadowOf(app.packageManager).getInternalMutablePackageInfo(app.packageName).versionName = VERSION
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller!!.get()
        // «Что произошло сегодня» moves each coin from its price the day before yesterday (PerformanceSeries.priceAt):
        // with daily prices up to yesterday that is another day of the walk every day. The pages are drawn as on the
        // day they were recorded instead: the daily prices up to the day before it, the charts' clock at its noon.
        fixture.seed(LocalDate.parse(RECORDED))
        fixture.set("chartClock", LongSupplier { NOON })
        // «Биржи» says when Binance's balances were taken («обновлено 00:00»); the fixture takes them now. Taken at a
        // fixed time instead (UTC), the page says the same in every run; a time to come is never too old, so the page
        // does not ask the exchange for new ones.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        val exchanges = app.getSharedPreferences(EXCHANGES, 0)
        val snapshot = exchanges.getString(BINANCE, null)!!.replace(Regex("\"at\":\\d+"), "\"at\":$TAKEN_AT")
        exchanges.edit().putString(BINANCE, snapshot).commit()
        // Binance is counted in the open portfolio, as an exchange is in the portfolio it is connected in.
        Exchanges.setBook(app, Exchanges.BINANCE, null)
    }

    /**
     * The activity goes and what it left scheduled runs: work left pending at the end of a test keeps every
     * later Compose test in this JVM from getting idle (see AnalyticsPageTest).
     */
    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        AppLanguage.use(false)
        AuroraTheme.setMode(RuntimeEnvironment.getApplication(), "light")
        TimeZone.setDefault(zone)
    }

    /** Opens [section] as the navigation does and lets what it started settle; the window it is drawn in. */
    private fun show(section: String): View {
        fixture.set("selectedCoinId", null)
        fixture.set("assetHistoryCoin", null)
        fixture.set("selectedSection", section)
        fixture.invoke("render")
        settle()
        return fixture.activity.window.decorView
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

    /** Where the title of [page] is on screen: its top line. */
    private fun titleTop(root: View, page: Page): Int {
        val title = shownText(page.title)
        val shown = UiNodes.texts(root).firstOrNull { it.value == title }
        assertNotNull("«$title» is on the page", shown)
        return shown!!.bounds.top
    }

    /**
     * A finger drags the page up by [distance] pixels and stops before it lets go, so the page does not fling on: the
     * page moves as a drag moves it, whatever draws it.
     */
    private fun drag(root: View, distance: Int) {
        val x = root.width / 2f
        val from = root.height * START_PART
        val down = SystemClock.uptimeMillis()
        var time = down
        fun send(action: Int, y: Float) {
            val event = MotionEvent.obtain(down, time, action, x, y, 0)
            root.dispatchTouchEvent(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, from)
        for (step in 1..DRAG_STEPS) {
            time += FRAME_MS
            send(MotionEvent.ACTION_MOVE, from - distance * step / DRAG_STEPS.toFloat())
        }
        time += HOLD_MS
        send(MotionEvent.ACTION_MOVE, from - distance)
        send(MotionEvent.ACTION_UP, from - distance)
        settle()
    }

    @Test fun everyStateOfThePagesIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            for (scene in SCENES) {
                PAGES.mapNotNullTo(wrong) { page -> compare(theme, english, scene, page, out) }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to pages/.
        assertEquals("Pages not drawn as recorded", emptyList<String>(), wrong)
    }

    /** Draws [page] in [scene] and compares it with its recorded picture: what is wrong, or null. */
    private fun compare(theme: String, english: Boolean, scene: Scene, page: Page, out: File?): String? {
        start(theme, english)
        scene.prepare(fixture)
        val root = show(page.section)
        val drawn = drawn(root)
        val name = "$theme-${if (english) "en" else "ru"}-${page.section.replace('/', '-')}-${scene.name}"
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) }
            ?: return "$name: not recorded"
        val differs = DrawnPictures.keepIfDifferent("PageLookTest-$name", recorded, drawn) != null
        return if (differs) "$name: drawn differently" else null
    }

    @Test fun aPageDrawnAgainKeepsItsPlace() {
        start("light", false)
        for (page in LONG_PAGES) {
            var root = show(page.section)
            val top = titleTop(root, page)
            drag(root, DRAG_PX)
            val moved = titleTop(root, page)
            assertTrue("${page.section}: the drag moved the page up (from $top to $moved)", moved < top)
            // The prices or the ledger changed: the page is drawn again.
            fixture.invoke("render")
            settle()
            root = fixture.activity.window.decorView
            assertEquals("${page.section}: drawn again where it was", moved, titleTop(root, page))
        }
    }

    @Test fun aPageOpenedAgainStartsAtItsTop() {
        start("light", false)
        for (page in LONG_PAGES) {
            var root = show(page.section)
            val top = titleTop(root, page)
            drag(root, DRAG_PX)
            assertTrue("${page.section}: the drag moved the page up", titleTop(root, page) < top)
            show("portfolio")
            root = show(page.section)
            assertEquals("${page.section}: opened again at its top", top, titleTop(root, page))
        }
    }

    private companion object {
        /** Where the pictures are recorded: one for each page, state, look and language. */
        const val FOLDER = "pages"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L

        /** The drag: from three quarters down the window, up by 1200 pixels in 30 moves a frame apart, held 300 ms. */
        const val START_PART = 0.75f
        const val DRAG_PX = 1200
        const val DRAG_STEPS = 30
        const val FRAME_MS = 16L
        const val HOLD_MS = 300L

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
        val PAGES = listOf(
            Page("today", "Что произошло сегодня"),
            Page("insights", "Анализ портфеля"),
            Page("exchanges", "Биржи и кошельки"),
            Page("exchange/binance", "Binance"),
            Page("other", "Другие активы"),
            Page("settings", "Настройки"),
            Page("security", "Безопасность"),
            Page("sections", "Разделы"),
        )

        /** The day the pictures were recorded (UTC), and its noon: what the pages take as now. */
        const val RECORDED = "2026-12-09"
        const val NOON = 1_796_817_600_000L

        /** Where the fixture keeps Binance's last balances, and the time they are taken at: 2100-01-01 00:00 UTC. */
        const val EXCHANGES = "coinfolio_exchanges_v1"
        const val BINANCE = "snapshot/binance"
        const val TAKEN_AT = 4_102_444_800_000L

        /** The app's version «Настройки» says, as the settings dialogs' tests have it. */
        const val VERSION = "9.9.9"

        /** The pages longer than the screen with the fixture's portfolio: the others fit on it. */
        val LONG_PAGES = PAGES.filter { it.section == "insights" || it.section == "exchanges" }
        val SCENES = listOf(
            Scene("portfolio") { },
            Scene("hidden") { set("balancesHidden", true) },
            Scene("loading") { set("purchasesLoaded", false) },
        )
    }
}
