package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.AutomaticHistory
import com.coinfolio.portfolio.ui.quotes.QuoteState
import com.coinfolio.portfolio.ui.quotes.QuotesViewModel
import com.google.firebase.FirebaseApp
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.function.LongSupplier
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
 * The buttons on the pages (KitPageButton) in the real MainActivity, as a screen reader, a finger and the
 * screen meet them: the portfolio's «Анализ портфеля» and, when the sync failed, «Аккаунт и синхронизация»; the
 * coin's «Купить» and «Операция»; «Добавить покупку»; the history's «Повторить загрузку», «Обновить цены и
 * историю» (unusable while prices load) and, when a history is damaged, «Начать историю заново» and «Начать
 * историю актива заново»; on «Биржи и кошельки» the exchanges' «Отключить» (said «Отключить Binance») and «Подключить
 * OKX», and on its tab of hardware wallets a wallet's «Добавить адрес Ledger»; on the page of an exchange its
 * «Обновить» (unusable while the exchange answers). Each is said as a button by its text (or its description), is
 * 48dp high, can be used or not, does what it says when tapped, is in English in English, and is drawn in the light
 * and dark themes and in English, at rest, held under a finger and after it, and unusable, exactly as recorded in
 * buttons/buttons.png.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class PageButtonsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()

    /**
     * A page: its [section], the coin it shows ([coin]) or whose history it shows ([history]), in a [state] (the
     * sync failed, the history download must be retried, prices or an exchange are loading, the histories are
     * damaged), with its [buttons] in order.
     */
    private class Scene(
        val name: String,
        val section: String,
        val buttons: List<PageButton>,
        val coin: String? = null,
        val state: State = State.USUAL,
        val history: String? = null,
    )

    private enum class State { USUAL, SYNC_FAILED, HISTORY_RETRY, PRICES_LOADING, EXCHANGE_LOADING, DAMAGED, WALLETS }

    /** A button: what a screen reader says ([said]), the [label] on it, and whether it can be [used]. */
    private class PageButton(val said: String, val label: String = said, val used: Boolean = true)

    /** The app in [theme] and in English or Russian, signed in with the fixture's portfolio and a Binance key. */
    private fun start(theme: String, english: Boolean, motion: Boolean = true) {
        controller?.pause()?.stop()?.destroy()
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(english)
        AuroraTheme.setMode(app, theme)
        OfflineQuotes.install(app)
        app.getSharedPreferences("MainActivity", 0).edit().putBoolean(AuroraMotion.PREFERENCE, motion).commit()
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller!!.get()
        fixture.seed()
        // The history charts are calculated anew each hour: with their clock held, a new hour during the test
        // does not show «Подготавливаем историю…» in place of the panel's status and its buttons.
        val now = System.currentTimeMillis()
        fixture.set("chartClock", LongSupplier { now })
        // The coin's history is read from the disk before a scene marks it damaged, so the read cannot undo that.
        (fixture.invoke("recorder") as BalanceRecorder).forAsset("bitcoin")
        diskRead()
    }

    /** Waits until what was read from the disk has arrived: the disk works one task at a time, in order. */
    private fun diskRead() {
        val app = AppContainer.of(fixture.activity)
        var done = false
        app.historyDisk.submit(app.scope, { 0 }) { done = true }
        waitFor { done }
    }

    /** Runs the main thread until [ready], in real time: the history is read and calculated off it. */
    private fun waitFor(ready: () -> Boolean) {
        var waited = 0
        while (!ready() && waited++ < WAIT_STEPS) {
            shadowOf(Looper.getMainLooper()).idle()
            // The page's Compose view stays and shows the page drawn again in a frame to come.
            compose.mainClock.advanceTimeByFrame()
            Thread.sleep(WAIT_MS)
        }
        assertTrue("Ready in time", ready())
    }

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        AppLanguage.use(false)
    }

    /** The exchanges page's refreshes under way. */
    @Suppress("UNCHECKED_CAST")
    private fun exchangesLoading(): MutableSet<String> {
        val page = (fixture.get("pages") as PageGraph).exchanges()
        return ExchangesScreen::class.java.getDeclaredField("busy").apply { isAccessible = true }
            .get(page) as MutableSet<String>
    }

    /** The exchanges page's last error per exchange; a refresh clears it as it starts. */
    @Suppress("UNCHECKED_CAST")
    private fun exchangeErrors(): MutableMap<String, String> {
        val page = (fixture.get("pages") as PageGraph).exchanges()
        return ExchangesScreen::class.java.getDeclaredField("errors").apply { isAccessible = true }
            .get(page) as MutableMap<String, String>
    }

    /** Prices are being loaded, or not: the page then shows its price refresh unusable. */
    @Suppress("UNCHECKED_CAST")
    private fun pricesLoading(loading: Boolean) {
        val model = fixture.invoke("quotesModel") as QuotesViewModel
        val state = QuotesViewModel::class.java.getDeclaredField("mutable").apply { isAccessible = true }
            .get(model) as MutableStateFlow<QuoteState>
        state.value = state.value.copy(busy = loading)
    }

    /** The price status and refresh at the end of the history panel, as the page keeps them to make it usable again. */
    private fun priceRefresh(): HistoryStatus {
        val controls = fixture.invoke("quoteControls")
        return controls.javaClass.getDeclaredField("priceLines").apply { isAccessible = true }
            .get(controls) as HistoryStatus
    }

    /** Draws [scene] in its state and lets what it started settle. */
    private fun show(scene: Scene) {
        fixture.set("cloudError", if (scene.state == State.SYNC_FAILED) "Нет доступа" else null)
        val retry = scene.state == State.HISTORY_RETRY
        fixture.set("historyStatus", if (retry) AutomaticHistory.Status.RETRY else AutomaticHistory.Status.DONE)
        pricesLoading(scene.state == State.PRICES_LOADING)
        val damage = if (scene.state == State.DAMAGED) DAMAGE else null
        fixture.set("historyWarning", damage)
        (fixture.invoke("recorder") as BalanceRecorder).forAsset("bitcoin")!!.warning = damage
        exchangesLoading().clear()
        if (scene.state == State.EXCHANGE_LOADING) exchangesLoading() += "binance"
        // «Биржи и кошельки» on its first tab, the exchanges, or on the tab of the hardware wallets.
        (fixture.get("pages") as PageGraph).connectionsMemory().restore(if (scene.state == State.WALLETS) 1 else 0, "")
        fixture.set("selectedCoinId", scene.coin)
        fixture.set("assetHistoryCoin", scene.history)
        fixture.set("selectedSection", scene.section)
        fixture.invoke("render")
        settle()
        // A history page shows its status and buttons once its chart is calculated.
        waitFor { fixture.get("pendingChart") == null }
        settle()
    }

    private fun root(): View = fixture.activity.window.decorView

    /** Runs what is due, with the clock moved on so a page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun said(text: String) = shownText(text)

    /** The buttons of the pages on screen, in drawing order. */
    private fun buttons(): List<UiNodes.Node> {
        val known = SCENES.flatMap { scene -> scene.buttons.map { said(it.said) } }.toSet()
        return UiNodes.all(root()).filter { it.description in known }
    }

    /** The button said to be [text], brought onto the screen as a ScrollView brings a View's rectangle on it. */
    private fun onScreen(text: String): UiNodes.Node {
        // All of the button, also what the page has scrolled out of sight.
        val found = UiNodes.all(root(), whole = true).firstOrNull { it.description == said(text) }
        assertNotNull("«${said(text)}» is on the page", found)
        // A page showing its parts scrolls them; a long portfolio's list scrolls itself.
        val page = if (fixture.get("column") != null) fixture.get("pageView") as View else null
        if (page != null) {
            showOnPage(page, fixture.get("columnScroll") as ScrollState, found!!.bounds)
        } else {
            // The button's own rectangle, in its holder.
            val holder = found!!.holder
            val at = IntArray(2).also { holder.getLocationOnScreen(it) }
            holder.requestRectangleOnScreen(Rect(found.bounds).apply { offset(-at[0], -at[1]) }, true)
        }
        settle()
        return UiNodes.find(root(), said(text))!!
    }

    /** The buttons on screen are those of [scene], each a usable (or not) button 48dp high showing its label. */
    private fun assertButtons(scene: Scene) {
        val name = scene.name
        assertEquals("$name: the buttons", scene.buttons.map { said(it.said) }, buttons().map { it.description })
        val height = Math.round(BUTTON_DP * fixture.activity.resources.displayMetrics.density)
        for (expected in scene.buttons) {
            val button = onScreen(expected.said)
            val said = said(expected.said)
            assertTrue("$name: «$said» is said to be a button", button.button)
            assertEquals("$name: «$said» can be used", expected.used, button.enabled)
            assertEquals("$name: «$said» is 48dp high", height, button.bounds.height())
            val shown = UiNodes.texts(root()).filter { Rect(button.bounds).contains(it.bounds) }.map { it.value }
            assertEquals("$name: «$said» shows its label", listOf(said(expected.label)), shown)
        }
    }

    @Test fun everyPageHasItsButtonsSaidAsButtons() {
        start("light", english = false)
        for (scene in SCENES) {
            show(scene)
            assertButtons(scene)
        }
    }

    @Test fun inEnglishEveryButtonIsSaidAndShownInEnglish() {
        start("light", english = true)
        for ((scene, english) in SCENES.zip(ENGLISH)) {
            show(scene)
            assertEquals("${scene.name}: in English", english, buttons().map { it.description })
            for (button in scene.buttons) assertTrue(button.said, said(button.label).none { it in 'а'..'я' })
            assertButtons(scene)
        }
    }

    /**
     * A dialog [tap] opened, closed again; [check] looks at it first. Its window is drawn after each layout, as on a
     * device ([WindowFrames]): a form's text fields drawn by Compose finish their layout as the window is drawn.
     */
    private fun opens(tap: () -> Unit, check: (android.app.Dialog) -> Unit = {}) {
        val before = ShadowDialog.getLatestDialog()
        tap()
        val shown = ShadowDialog.getLatestDialog()
        assertTrue("A dialog opened", shown !== before && shown.isShowing)
        WindowFrames.drawAfterLayout(shown.window!!)
        settle()
        check(shown)
        shown.dismiss()
        settle()
    }

    private fun tap(text: String) {
        assertTrue("«$text» handled the tap", onScreen(text).click())
    }

    @Test fun whileSavingTheSyncLineOffersNoWayToTheAccount() {
        start("light", english = false)
        fixture.set("pendingWrites", true)
        show(HOME)
        val line = UiNodes.texts(root()).map { it.value }
        assertTrue("The sync line says it is saving: $line", "◷ Сохраняем…" in line)
        assertButtons(HOME)
    }

    @Test fun eachButtonDoesWhatItSays() {
        start("light", english = false)
        show(HOME)
        tap(ANALYSIS)
        settle()
        assertEquals("«Анализ портфеля» opens the analysis", "insights", fixture.get("selectedSection"))
        show(SYNC_FAILED)
        tap("Аккаунт и синхронизация")
        settle()
        assertEquals("«Аккаунт и синхронизация» opens the settings", "settings", fixture.get("selectedSection"))
        show(COIN)
        opens({ tap("Операция") }) { menu ->
            assertEquals("Sale, swap, income, fee, actual balance, price alert", 6, UiDialogs.items(menu).size)
        }
        show(COIN)
        opens({ tap("Купить") }) // the purchase form
        show(PURCHASES)
        opens({ tap("+  Добавить покупку") })
        show(EXCHANGES)
        opens({ tap("Подключить OKX") })
        show(EXCHANGES)
        opens({ tap("Отключить Binance") }) { confirm ->
            assertTrue(UiDialogs.title(confirm)!!.startsWith("Отключить Binance"))
        }
        show(EXCHANGE)
        tap("Обновить")
        assertTrue("«Обновить» starts a refresh of Binance", "binance" in exchangesLoading())
        for (download in listOf("Повторить загрузку", "↻ Обновить цены и историю")) {
            show(HISTORY)
            fixture.set("downloadedHistoryKey", EARLIER_KEY)
            tap(download)
            assertNotEquals("«$download» downloads the history again", EARLIER_KEY, fixture.get("downloadedHistoryKey"))
        }
        // The portfolio's history is opened as for a signed-in account, so there is one to start again.
        (fixture.invoke("recorder") as BalanceRecorder).open("page-buttons")
        settle()
        show(DAMAGED)
        opens({ tap("Начать историю заново") }) { question ->
            assertEquals("Начать историю заново?", UiDialogs.title(question))
        }
        show(COIN_DAMAGED)
        opens({ tap("Начать историю актива заново") }) { question ->
            assertTrue(UiDialogs.message(question)!!.startsWith("История Bitcoin (BTC)"))
        }
    }

    /** A finger put down on the middle of [button] and lifted: a tap as the screen sees it. */
    private fun touchTap(button: UiNodes.Node) {
        touch(MotionEvent.ACTION_DOWN, button.bounds.exactCenterX(), button.bounds.exactCenterY())
        touch(MotionEvent.ACTION_UP, button.bounds.exactCenterX(), button.bounds.exactCenterY())
        settle()
    }

    @Test fun anUnusableButtonIgnoresATap() {
        start("light", english = false)
        show(LOADING)
        val refresh = onScreen("Обновить")
        assertFalse("«Обновить» waits while Binance loads", refresh.enabled)
        // As if the refresh ended with an error, before the page is drawn again. A refresh that
        // starts clears the error at once, so the error tells whether a tap started one.
        exchangesLoading().clear()
        exchangeErrors()["binance"] = EARLIER_ERROR
        touchTap(refresh)
        assertEquals("A tap on the unusable «Обновить» starts nothing", EARLIER_ERROR, exchangeErrors()["binance"])
        show(EXCHANGE)
        val usable = onScreen("Обновить")
        exchangeErrors()["binance"] = EARLIER_ERROR
        touchTap(usable)
        assertNotEquals("A tap on the usable one starts a refresh", EARLIER_ERROR, exchangeErrors()["binance"])
    }

    @Test fun aButtonMadeUsableAgainIsUsable() {
        start("light", english = false)
        show(PRICES_LOADING)
        assertFalse("«↻» waits while prices load", onScreen("↻ Обновить цены и историю").enabled)
        // The prices came: the page makes the same button usable again without drawing itself anew.
        pricesLoading(false)
        priceRefresh().usable(true)
        settle()
        val refresh = onScreen("↻ Обновить цены и историю")
        assertTrue("«↻» can be used again", refresh.enabled)
        fixture.set("downloadedHistoryKey", EARLIER_KEY)
        touchTap(refresh)
        assertNotEquals("A tap on it downloads the history again", EARLIER_KEY, fixture.get("downloadedHistoryKey"))
    }

    @Test fun withTheAppsMotionOffAHeldButtonOnlyDarkens() {
        start("light", english = false, motion = false)
        show(COIN)
        val buy = onScreen("Купить")
        val lines = lines(buy)
        val rest = crop(lines)
        hold("Купить")
        val held = crop(lines)
        release()
        val y = rest.height / 2
        val inside = buy.bounds.left + INSIDE_PX
        assertNotEquals("Held, «Купить» darkens", rest.getPixel(inside, y), held.getPixel(inside, y))
        // A button shrunk under the finger would leave the page showing just inside its edge.
        val edge = buy.bounds.left + EDGE_PX
        assertEquals("Held, «Купить» keeps its size", held.getPixel(inside, y), held.getPixel(edge, y))
    }

    @Test fun everyButtonIsDrawnAsRecorded() {
        val bands = mutableListOf<Pair<String, Bitmap>>()
        for ((theme, english) in RUNS) {
            start(theme, english)
            val run = "$theme${if (english) " en" else ""}"
            for (scene in SCENES) {
                show(scene)
                for (button in scene.buttons) bands += "$run ${scene.name} «${button.said}»" to band(button.said)
                for (held in scene.held) {
                    val lines = lines(onScreen(held))
                    hold(held)
                    bands += "$run ${scene.name} «$held» held" to crop(lines)
                    release()
                    bands += "$run ${scene.name} «$held» released" to crop(lines)
                }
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
            FileOutputStream(File(dir, "buttons.png")).use { drawn.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val stream = javaClass.classLoader!!.getResourceAsStream(RECORDED)
        assertNotNull("$RECORDED is missing: run with SCREENS_OUT=<dir> and copy buttons.png", stream)
        val recorded = stream.use { BitmapFactory.decodeStream(it) }
        DrawnPictures.keepIfDifferent("PageButtonsTest", recorded, drawn)
        assertEquals("Every button is as wide as recorded", recorded.width, drawn.width)
        assertEquals("Every button is as high as recorded", recorded.height, drawn.height)
        val wrong = mutableListOf<String>()
        top = 0
        for ((name, band) in bands) {
            val differs = (top until top + band.height).any { y ->
                (0 until drawn.width).any { x -> recorded.getPixel(x, y) != drawn.getPixel(x, y) }
            }
            if (differs) wrong += name
            top += band.height
        }
        assertEquals("Buttons drawn differently", emptyList<String>(), wrong)
    }

    /** The buttons held in [this] scene to draw them under a finger: one of each kind and the unusable one. */
    private val Scene.held: List<String>
        get() = when (this) {
            COIN -> listOf("Купить", "Операция")
            HISTORY -> listOf("↻ Обновить цены и историю")
            PRICES_LOADING -> listOf("↻ Обновить цены и историю")
            PURCHASES -> listOf("+  Добавить покупку")
            LOADING -> listOf("Обновить")
            else -> emptyList()
        }

    /** The screen lines of [button]. */
    private fun lines(button: UiNodes.Node): IntRange = button.bounds.top until button.bounds.bottom

    /** The lines of the button said to be [text], on screen, as drawn now. */
    private fun band(text: String): Bitmap = crop(lines(onScreen(text)))

    /** [lines] of the screen as it is drawn now. */
    private fun crop(lines: IntRange): Bitmap {
        val screen = drawn(root())
        return Bitmap.createBitmap(screen, 0, lines.first, screen.width, lines.last - lines.first + 1)
    }

    /** A finger put down on the middle of the button said to be [text], and held. */
    private fun hold(text: String) {
        val button = UiNodes.find(root(), said(text))!!
        touch(MotionEvent.ACTION_DOWN, button.bounds.exactCenterX(), button.bounds.exactCenterY())
        settle()
        // A scrolling page waits a moment before a touch shows as a press: a View counts it on the looper's
        // clock, Compose on the test's frame clock, which only moves by itself while something animates.
        compose.mainClock.advanceTimeBy(PRESS_WAIT_MS)
        settle()
    }

    /** The held finger leaves the screen without tapping. */
    private fun release() {
        touch(MotionEvent.ACTION_CANCEL, 0f, 0f)
        settle()
    }

    private fun touch(action: Int, x: Float, y: Float) {
        val at = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(at, at, action, x, y, 0)
        root().dispatchTouchEvent(event)
        event.recycle()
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
        const val RECORDED = "buttons/buttons.png"
        const val BUTTON_DP = 48
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L
        const val WAIT_STEPS = 1000
        const val EDGE_PX = 2
        const val PRESS_WAIT_MS = 300L
        const val INSIDE_PX = 40
        const val WAIT_MS = 10L
        const val EARLIER_ERROR = "an earlier error"
        const val EARLIER_KEY = "an earlier download"
        const val DAMAGE = "a damaged file"
        const val ANALYSIS = "Анализ портфеля: структура, риск и главные факторы результата"
        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
        val HOME = Scene("home", "portfolio", listOf(PageButton(ANALYSIS, "✦  Анализ портфеля")))
        val SYNC_FAILED = Scene(
            "sync failed",
            "portfolio",
            listOf(PageButton(ANALYSIS, "✦  Анализ портфеля"), PageButton("Аккаунт и синхронизация")),
            state = State.SYNC_FAILED,
        )
        val COIN = Scene("coin", "portfolio", listOf(PageButton("Купить"), PageButton("Операция")), coin = "bitcoin")
        val PURCHASES = Scene("purchases", "purchases", listOf(PageButton("+  Добавить покупку")))
        val HISTORY = Scene(
            "history",
            "history",
            listOf(PageButton("Повторить загрузку"), PageButton("↻ Обновить цены и историю")),
            state = State.HISTORY_RETRY,
        )
        val PRICES_LOADING = Scene(
            "prices loading",
            "history",
            listOf(PageButton("↻ Обновить цены и историю", used = false)),
            state = State.PRICES_LOADING,
        )
        val DAMAGED = Scene(
            "damaged history",
            "history",
            listOf(PageButton("Начать историю заново"), PageButton("↻ Обновить цены и историю")),
            state = State.DAMAGED,
        )
        val COIN_DAMAGED = Scene(
            "damaged coin history",
            "portfolio",
            listOf(PageButton("Начать историю актива заново"), PageButton("↻ Обновить цены и историю")),
            state = State.DAMAGED,
            history = "bitcoin",
        )
        val EXCHANGES = Scene(
            "exchanges",
            "exchanges",
            listOf(
                PageButton("Отключить Binance", "Отключить"),
                PageButton("Подключить OKX"),
            ),
        )
        val WALLETS = Scene(
            "hardware wallets",
            "exchanges",
            listOf(PageButton("Добавить адрес Ledger")),
            state = State.WALLETS,
        )
        val EXCHANGE = Scene("exchange", "exchange/binance", listOf(PageButton("Обновить")))
        val LOADING = Scene(
            "exchange loading",
            "exchange/binance",
            listOf(PageButton("Обновить", used = false)),
            state = State.EXCHANGE_LOADING,
        )
        val SCENES = listOf(
            HOME, SYNC_FAILED, COIN, PURCHASES, HISTORY, PRICES_LOADING, DAMAGED, COIN_DAMAGED, EXCHANGES, WALLETS,
            EXCHANGE, LOADING,
        )
        val ENGLISH = listOf(
            listOf("Portfolio analysis: structure, risk and main drivers of the result"),
            listOf("Portfolio analysis: structure, risk and main drivers of the result", "Account and sync"),
            listOf("Buy", "Operation"),
            listOf("+  Add purchase"),
            listOf("Retry download", "↻ Refresh prices and history"),
            listOf("↻ Refresh prices and history"),
            listOf("Restart history", "↻ Refresh prices and history"),
            listOf("Restart asset history", "↻ Refresh prices and history"),
            listOf("Disconnect Binance", "Connect OKX"),
            listOf("Add a Ledger address"),
            listOf("Refresh"),
            listOf("Refresh"),
        )
    }
}
