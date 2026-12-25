package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.google.firebase.FirebaseApp
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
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
import org.robolectric.shadows.ShadowDialog

/**
 * The heading row of every inner page (the back button, the title, the eye and the page's own buttons)
 * and of a coin's page (the back button and the eye, no title) in the real MainActivity, as a screen
 * reader, a finger and the screen meet it: its controls in order with the title among them, what each
 * control does, and its pixels in the light and dark themes and in English, drawn exactly as recorded in
 * headings/headings.png.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class PageHeadingTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()

    /**
     * A page: its [section] (and the [coin] whose history it shows, or the coin whose own page it is,
     * [opened]), the control its heading row is found by, its [title] (none on a coin's page) and the
     * controls of the row in order.
     */
    private class Page(
        val section: String,
        val coin: String?,
        val first: String,
        val title: String?,
        val controls: List<String>,
        val opened: String? = null,
    ) {
        /** What a failure names the page by. */
        val name get() = if (opened == null) section else "coin $opened"
    }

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
    }

    /**
     * The activity goes and what it left scheduled runs: work left pending at the end of a test keeps every
     * later Compose test in this JVM from getting idle (see AnalyticsPageTest).
     */
    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        AppLanguage.use(false)
    }

    /** Draws [page] and lets what it started settle; the window it is drawn in. */
    private fun show(page: Page): View {
        fixture.set("selectedCoinId", page.opened)
        fixture.set("assetHistoryCoin", page.coin)
        fixture.set("selectedSection", page.section)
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

    private fun spoken(label: String) = shownText(label)

    /** The heading row of [page]: the screen lines from the top to the bottom of the control it is found by. */
    private fun band(root: View, page: Page): IntRange {
        val first = UiNodes.find(root, spoken(page.first))
        assertNotNull("${page.name}: «${page.first}» is on screen", first)
        return first!!.bounds.top until first.bounds.bottom
    }

    private fun controls(root: View, band: IntRange) = UiNodes.all(root).filter { it.bounds.centerY() in band }

    private fun tap(page: Page, label: String) {
        val root = show(page)
        val control = controls(root, band(root, page)).firstOrNull { it.description == label }
        assertNotNull("${page.name}: «$label» is in the heading", control)
        assertTrue("${page.name}: «$label» handled the tap", control!!.click())
        settle()
    }

    @Test fun everyHeadingHasItsControlsInOrderAndItsTitle() {
        start("light", english = false)
        val density = fixture.activity.resources.displayMetrics.density
        val button = Math.round(BUTTON_DP * density)
        // Where the settings page's row starts (its back button) and ends (its eye).
        var start = -1
        var end = -1
        for (page in PAGES) {
            val root = show(page)
            val band = band(root, page)
            val controls = controls(root, band)
            assertEquals(page.name, page.controls, controls.map { it.description })
            for (control in controls) {
                assertEquals("${page.name}: «${control.description}» is 48dp wide", button, control.bounds.width())
                assertEquals("${page.name}: «${control.description}» is 48dp high", button, control.bounds.height())
                if (control.description != EYE) assertTrue("«${control.description}» is a button", control.button)
            }
            val texts = UiNodes.texts(root).filter { it.bounds.centerY() in band }
            assertEquals(page.name, listOfNotNull(page.title), texts.map { it.value })
            if (page.title == null) {
                // A coin's page: the back button where the settings page has it, the eye at the row's end.
                assertEquals("${page.name}: the back button starts the row", start, controls.first().bounds.left)
                assertEquals("${page.name}: the eye ends the row", end, controls.last().bounds.right)
                continue
            }
            if (page.name == "settings") {
                start = controls.first().bounds.left
                end = controls.last().bounds.right
            }
            val title = texts.single().bounds
            val before = controls.lastOrNull { it.bounds.right <= title.left }
            val after = controls.firstOrNull { it.bounds.left >= title.right }
            // Settings has its icon between the back button and the title.
            val glyph = if (page.name == "settings") Math.round(GLYPH_DP * density) else 0
            val left = (before?.bounds?.right ?: title.left) + glyph
            assertEquals("${page.name}: the title starts after the back button", left, title.left)
            val right = after?.bounds?.left ?: title.right
            assertEquals("${page.name}: the title ends at the eye", right, title.right)
        }
    }

    @Test fun theBackButtonOpensThePortfolioOrTheCoinWhoseHistoryWasShown() {
        start("light", english = false)
        for (page in PAGES.filter { it.first != EYE }) {
            tap(page, page.first)
            assertEquals(page.name, "portfolio", fixture.get("selectedSection"))
            assertEquals(page.name, page.coin, fixture.get("selectedCoinId"))
            assertEquals(page.name, null, fixture.get("assetHistoryCoin"))
        }
    }

    @Test fun theEyeInAHeadingHidesTheAmountsAndShowsThemAgain() {
        start("light", english = false)
        val settings = PAGES.first { it.section == "settings" }
        tap(settings, EYE)
        assertEquals(true, fixture.get("balancesHidden"))
        tap(settings, "Показать все суммы")
        assertEquals(false, fixture.get("balancesHidden"))
        val analytics = PAGES.first { it.section == "analytics" }
        tap(analytics, EYE)
        assertEquals(true, fixture.get("balancesHidden"))
        val coin = PAGES.first { it.opened != null }
        tap(coin, "Показать все суммы")
        assertEquals(false, fixture.get("balancesHidden"))
        tap(coin, EYE)
        assertEquals(true, fixture.get("balancesHidden"))
    }

    @Test fun thePurchasesHeadingOffersTheOrderAndTheExport() {
        start("light", english = false)
        val purchases = PAGES.first { it.section == "purchases" }
        // The dialog opened last, of whatever kind (a platform dialog or KitDialog).
        tap(purchases, "Порядок покупок")
        assertEquals("Порядок покупок", UiDialogs.title(ShadowDialog.getLatestDialog()))
        ShadowDialog.getLatestDialog().dismiss()
        tap(purchases, "Экспорт")
        assertEquals("Экспорт", UiDialogs.title(ShadowDialog.getLatestDialog()))
        ShadowDialog.getLatestDialog().dismiss()
    }

    @Test fun everyHeadingIsDrawnAsRecorded() {
        val bands = mutableListOf<Pair<String, Bitmap>>()
        // What each band showed, for a failure to say: CI keeps no picture this test can be read from.
        val shown = mutableMapOf<String, String>()
        for ((theme, english) in RUNS) {
            start(theme, english)
            for (page in PAGES) {
                val root = show(page)
                val band = band(root, page)
                val screen = drawn(root)
                val name = "$theme${if (english) " en" else ""} ${page.name}"
                bands += name to Bitmap.createBitmap(screen, 0, band.first, screen.width, band.last - band.first + 1)
                shown[name] = "rows ${band.first}..${band.last} show ${shownIn(root, band)}"
            }
        }
        val height = bands.sumOf { it.second.height }
        val drawn = Bitmap.createBitmap(bands[0].second.width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(drawn)
        var top = 0
        for ((_, band) in bands) {
            canvas.drawBitmap(band, 0f, top.toFloat(), null)
            top += band.height
        }
        System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let { dir ->
            FileOutputStream(File(dir, "headings.png")).use { drawn.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val stream = javaClass.classLoader!!.getResourceAsStream(RECORDED)
        assertNotNull("$RECORDED is missing: run with SCREENS_OUT=<dir> and copy headings.png", stream)
        val recorded = stream.use { BitmapFactory.decodeStream(it) }
        DrawnPictures.keepIfDifferent("PageHeadingTest", recorded, drawn)
        assertEquals("Every heading is as wide as recorded", recorded.width, drawn.width)
        assertEquals("Every heading is as high as recorded", recorded.height, drawn.height)
        val wrong = mutableListOf<String>()
        top = 0
        for ((name, band) in bands) {
            difference(recorded, drawn, top, band.height)?.let { wrong += "$name ($it; ${shown[name]})" }
            top += band.height
        }
        assertEquals("Headings drawn differently", emptyList<String>(), wrong)
    }

    /** The controls and texts of [root] across the rows of [band], each with where it is on screen. */
    private fun shownIn(root: View, band: IntRange): String {
        val controls = UiNodes.all(root).filter { it.bounds.bottom > band.first && it.bounds.top <= band.last }
            .map { "control «${it.description}» ${it.bounds.toShortString()}" }
        val texts = UiNodes.texts(root).filter { it.bounds.bottom > band.first && it.bounds.top <= band.last }
            .map { "text «${it.value}» ${it.bounds.toShortString()}" }
        return (controls + texts).joinToString(", ")
    }

    /**
     * Where [drawn] differs from [recorded] in its [height] rows from [top]: how many pixels, the columns and the
     * rows of the band they are in, and the first of them; null where every pixel is as recorded.
     */
    private fun difference(recorded: Bitmap, drawn: Bitmap, top: Int, height: Int): String? {
        var count = 0
        var left = Int.MAX_VALUE
        var right = -1
        var upper = Int.MAX_VALUE
        var lower = -1
        var first = ""
        for (y in top until top + height) {
            for (x in 0 until drawn.width) {
                val was = recorded.getPixel(x, y)
                val now = drawn.getPixel(x, y)
                if (was == now) continue
                if (count++ == 0) first = "first at ($x, ${y - top}): recorded #%08x, drawn #%08x".format(was, now)
                left = minOf(left, x)
                right = maxOf(right, x)
                upper = minOf(upper, y - top)
                lower = maxOf(lower, y - top)
            }
        }
        return if (count == 0) null else "$count pixels in columns $left..$right, rows $upper..$lower, $first"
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

    private companion object {
        const val RECORDED = "headings/headings.png"
        const val EYE = "Скрыть все суммы"
        const val BUTTON_DP = 48
        const val GLYPH_DP = 30
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L
        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
        val PAGES = listOf(
            Page("settings", null, "К портфелю", "Настройки", listOf("К портфелю", EYE)),
            Page("purchases", null, "К портфелю", "Покупки", listOf("К портфелю", EYE, "Порядок покупок", "Экспорт")),
            Page("analytics", null, EYE, "Аналитика", listOf(EYE)),
            Page("history", null, "Назад", "История портфеля", listOf("Назад")),
            Page("portfolio", "bitcoin", "Назад", "История · BTC", listOf("Назад")),
            Page("today", null, "Назад", "Что произошло сегодня", listOf("Назад")),
            Page("insights", null, "Назад", "Анализ портфеля", listOf("Назад")),
            Page("exchanges", null, "Назад", "Биржи и кошельки", listOf("Назад")),
            Page("exchange/binance", null, "Назад", "Binance", listOf("Назад")),
            Page("other", null, "Назад", "Другие активы", listOf("Назад")),
            Page("portfolio", null, "К портфелю", null, listOf("К портфелю", EYE), opened = "bitcoin"),
        )
    }
}
