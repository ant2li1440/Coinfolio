package com.coinfolio.portfolio

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.CloudRepository
import com.coinfolio.portfolio.data.ExchangeGateway
import com.coinfolio.portfolio.data.ExchangeRepository
import com.coinfolio.portfolio.data.Exchanges
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.TimeZone
import kotlinx.coroutines.test.StandardTestDispatcher
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The two pages of the exchanges as they are drawn, pixel for pixel, in every state they have. «Биржи» (where
 * exchanges are connected): nothing connected, Binance connected, after an error. The page of Binance (what it
 * holds): its balances, while it refreshes or first loads, after an error, with a coin the exchange has no price
 * for, with amounts hidden, not connected, and counted in a portfolio that is not the open one. In the light and
 * dark themes and in English. Each picture is recorded in exchanges/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class ExchangesPageLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private var hidden = false
    private val kit = ViewKit(activity, AuroraMotion(activity, activity.getSharedPreferences("m", 0)),
        CoinLogoLoader(activity)) { hidden }
    private val host = object : ExchangesScreen.Host {
        override fun amountsHidden() = hidden
        override fun recordedByTicker() = mapOf("BTC" to 0.5)
        override fun question() = KitDialog.Builder(activity) { false }
        override fun showForm(dialog: Dialog) = dialog.show()
        override fun sessionScope() = session.scope()
        override fun showingExchanges() = true
        override fun showingHome() = false
        override fun books() = listOf(CloudRepository.Book(LONG_TERM, "Долгосрок"))
        override fun render() = Unit
        override fun requestRender() = Unit
        override fun post(action: Runnable) = Unit
    }
    private val session = AccountSession(activity) { null }

    /** Binance and OKX as the test has them answer: with [failure], or with nothing to say on success. */
    private class Gateway : ExchangeGateway {
        var failure: String? = null

        override fun connect(context: Context, exchange: String, credentials: Exchanges.Credentials) {
            failure?.let { throw Exchanges.ExchangeException(it) }
        }

        override fun refresh(context: Context, exchange: String) {
            failure?.let { throw Exchanges.ExchangeException(it) }
        }
    }

    private val gateway = Gateway()

    /** Where the calls to the exchanges wait: a refresh the page starts stays under way. */
    private val exchange = StandardTestDispatcher()
    private val zone: TimeZone = TimeZone.getDefault()

    @Before fun start() {
        // The time a snapshot was taken is shown as HH:mm in the device's zone.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        AppContainer.of(activity).replaceExchanges(ExchangeRepository(activity, gateway, exchange))
    }

    @After fun stop() {
        TimeZone.setDefault(zone)
        AppLanguage.use(false)
        AuroraTheme.setMode(RuntimeEnvironment.getApplication(), "light")
        activity.setContentView(View(activity))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    /**
     * A state of a page: how it is set up before it is drawn, and whether it is the page of Binance ([one]) or
     * «Биржи».
     */
    private class Scene(
        val name: String,
        val one: Boolean = true,
        val prepare: ExchangesPageLookTest.(ExchangesScreen) -> Unit,
    )

    private fun forget() {
        for (name in listOf("coinfolio_exchange_keys_v1", "coinfolio_exchanges_v1"))
            activity.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
    }

    /** Binance connected; with a snapshot of its balances taken at [at] when [balances] are given. */
    private fun connectBinance(at: Long, balances: JSONArray?) {
        activity.getSharedPreferences("coinfolio_exchange_keys_v1", Context.MODE_PRIVATE).edit()
            .putString("binance", "sealed").commit()
        if (balances == null) return
        activity.getSharedPreferences("coinfolio_exchanges_v1", Context.MODE_PRIVATE).edit()
            .putString("snapshot/binance", JSONObject().put("at", at).put("balances", balances).toString()).commit()
    }

    private fun balance(asset: String, quantity: Double, price: Double?) =
        JSONObject().put("asset", asset).put("quantity", quantity).apply { if (price != null) put("price", price) }

    private fun balances() = JSONArray().put(balance("BTC", 0.25, 60000.0)).put(balance("USDT", 100.0, 1.0))

    /** The page as it looks in [scene]: drawn on a phone-wide column, as the app's page column holds it. */
    private fun draw(scene: Scene): Bitmap {
        forget()
        hidden = false
        val screen = ExchangesScreen(activity, kit, host)
        scene.prepare(this, screen)
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val side = kit.dp(SIDE_DP)
        column.setPadding(side, kit.dp(TOP_DP), side, kit.dp(BOTTOM_DP))
        column.setBackgroundColor(kit.palette.background)
        column.addPart(if (scene.one) screen.exchangePart(Exchanges.BINANCE) else screen.part())
        val scroll = ScrollView(activity)
        scroll.addView(column, ViewGroup.LayoutParams(-1, -2))
        activity.setContentView(scroll)
        settle()
        val width = activity.window.decorView.width
        column.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        column.layout(0, 0, column.measuredWidth, column.measuredHeight)
        settle()
        return Bitmap.createBitmap(column.width, column.height, Bitmap.Config.ARGB_8888)
            .also { column.draw(Canvas(it)) }
    }

    /** Runs what is due and lets Compose draw it. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Draws [scene] and holds it against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, scene: Scene, out: File?): String? {
        val drawn = draw(scene)
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("ExchangesPageLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyStateOfThePageIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            AppLanguage.use(english)
            AuroraTheme.setMode(RuntimeEnvironment.getApplication(), theme)
            kit.setPalette(AuroraTheme.palette(activity))
            for (scene in SCENES) {
                val name = "$theme-${if (english) "en" else "ru"}-${scene.name.replace(' ', '-')}"
                compare(name, scene, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to exchanges/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-connected.png`. */
        const val FOLDER = "exchanges"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        /** The page column's sides, top and bottom in the app (ScreenFrame on a phone). */
        const val SIDE_DP = 16
        const val TOP_DP = 10
        const val BOTTOM_DP = 24

        /** A snapshot taken in the future is fresh whenever the test runs, and always says 00:00. */
        const val FRESH = 4_102_444_800_000L // 2100-01-01 00:00 UTC

        /** A snapshot old enough to be refreshed as the page opens; it says 02:40. */
        const val STALE = 1_770_000_000_000L // 2026-02-02 02:40 UTC

        /** A portfolio of the account besides the main one, which is open. */
        const val LONG_TERM = "b1"

        const val SETTLE_STEPS = 6
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        /** Binance's refresh has ended with an error, shown until the next one starts. */
        private fun failed(test: ExchangesPageLookTest, screen: ExchangesScreen) = with(test) {
            connectBinance(FRESH, balances())
            gateway.failure = "Неверный ключ"
            screen.refresh("binance")
            exchange.scheduler.runCurrent()
            shadowOf(Looper.getMainLooper()).idle()
            gateway.failure = null
        }

        val SCENES = listOf(
            Scene("settings nothing connected", one = false) {},
            Scene("settings connected", one = false) { connectBinance(FRESH, balances()) },
            Scene("settings error", one = false) { screen -> failed(this, screen) },
            Scene("connected") { connectBinance(FRESH, balances()) },
            Scene("refreshing") { connectBinance(STALE, balances()) },
            Scene("first load") { connectBinance(FRESH, null) },
            Scene("error") { screen -> failed(this, screen) },
            Scene("no price") {
                connectBinance(FRESH, balances().put(balance("XYZ", 12.0, null)))
            },
            Scene("hidden amounts") {
                connectBinance(FRESH, balances())
                hidden = true
            },
            Scene("not connected") {},
            Scene("another portfolio") {
                connectBinance(FRESH, balances())
                Exchanges.setBook(activity, Exchanges.BINANCE, LONG_TERM)
            },
        )
    }
}
