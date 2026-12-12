package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.data.PriceSource
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.asset.AssetViewModel
import com.coinfolio.portfolio.ui.asset.COIN_HERO_TAG
import com.coinfolio.portfolio.ui.kit.EyeLook
import com.coinfolio.portfolio.ui.kit.HeadingEye
import com.coinfolio.portfolio.ui.kit.PagePart
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The row at the top of a coin's page — the coin's name in small capitals, its ticker, its rank by market cap and
 * its price, and its sign beside them — pixel for pixel as the screen shows it: with and without a rank, with the
 * amounts hidden, for a coin with a long name and ticker and for one with no letter of its own, and with where its
 * price came from and when (or where alone) under them. In the light and dark themes and in English, and with the
 * system's type made larger. Without the artwork behind the row (switched off): it is drawn apart from the row.
 * Each is recorded in coin-hero/, so the row can be drawn another way (by Compose) and shown to look the same. The
 * long name is one a user gave their coin: in English it is shown as written.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class CoinHeroLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val model = AssetViewModel(SavedStateHandle())

    private var scene = SCENES.first()

    /**
     * A coin's page: its [coin], its [rank] by market cap (none when null), whether amounts are [hidden], and where its
     * price came from ([source], none when null) and when it was quoted ([quotedAt], unknown when null).
     */
    private class Scene(
        val name: String,
        val coin: Portfolio.Asset,
        val rank: Int?,
        val hidden: Boolean = false,
        val source: PriceSource? = null,
        val quotedAt: Long? = null,
    )

    private val zone: TimeZone = TimeZone.getDefault()

    /** No artwork behind the row, in Russian, as the app starts; quote times on a clock in UTC. */
    @Before fun plain() {
        LivingArt.setEnabled(activity, false)
        AppLanguage.use(false)
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        AppLanguage.use(false)
        TimeZone.setDefault(zone)
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** The page of the scene being drawn: its coin with no position, at [PRICE]. */
    private fun page(kit: ViewKit) = CoinPage(activity, kit, object : CoinPage.Host {
        override fun amountsHidden() = scene.hidden
        override fun ledgerReady() = true
        override fun asset(coin: String) = scene.coin
        override fun holding(coin: String): Portfolio.Holding? = null
        override fun holdingValue(holding: Portfolio.Holding): Double? = null
        override fun quotes() = mapOf(scene.coin.id to PRICE)
        override fun ranks(): Map<String, Int> = scene.rank?.let { mapOf(scene.coin.id to it) } ?: emptyMap()
        override fun sources(): Map<String, PriceSource> =
            scene.source?.let { mapOf(scene.coin.id to it) } ?: emptyMap()
        override fun quotedAt(): Map<String, Long> = scene.quotedAt?.let { mapOf(scene.coin.id to it) } ?: emptyMap()
        override fun purchases() = emptyList<Portfolio.Purchase>()
        override fun operations() = emptyList<Portfolio.BalanceOperation>()
        override fun model() = model
        override fun eye() = HeadingEye(EyeLook(false, false, 0)) {}
        override fun back() = Unit
        override fun history(coin: String, title: String, top: Int): PagePart = NoHistory
        override fun forms(): OperationForms = error("No forms on this page")
        override fun question() = KitDialog.Builder(activity) { false }
        override fun render() = Unit
    })

    /** Runs what is due, with the clock moved on so the page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The page of [shown] on the screen in [palette]. */
    private fun show(shown: Scene, palette: AuroraTheme.Palette): View {
        scene = shown
        // No logos: the sign shows the coin's letter, as before a logo comes.
        val kit = ViewKit(activity, motion, CoinLogoLoader(activity).apply { close() }) { false }
            .apply { setPalette(palette) }
        val side = (SIDE_DP * activity.resources.displayMetrics.density).toInt()
        val content = coinPageView(activity, page(kit), shown.coin.id, palette.background, side)
        activity.setContentView(content)
        settle()
        return content
    }

    /** Where the row at the top of [page] is on screen: found by its tag, however the top is built. */
    private fun rowBounds(page: View): Rect = UiNodes.tagged(page, COIN_HERO_TAG).single()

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

    /** Draws [shown] and holds its row against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, shown: Scene, palette: AuroraTheme.Palette, out: File?): String? {
        val row = rowBounds(show(shown, palette))
        val screen = drawn(activity.window.decorView)
        assertTrue("$name: the row is on screen", row.top >= 0 && row.bottom <= screen.height)
        val drawn = Bitmap.createBitmap(screen, row.left, row.top, row.width(), row.height())
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("CoinHeroLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    /** Every scene in each of [runs] (a look and whether in English), named with [prefix]. */
    private fun assertDrawnAsRecorded(runs: List<Pair<String, Boolean>>, prefix: String = "") {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in runs) {
            AppLanguage.use(english)
            val palette = if (theme == "dark") AuroraTheme.dark() else AuroraTheme.light()
            for (shown in SCENES) {
                val name = "$prefix$theme-${if (english) "en" else "ru"}-${shown.name.replace(' ', '-')}"
                compare(name, shown, palette, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to coin-hero/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyStateIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS)

    /** With the system's type made larger: evenly on Android 13, less for large type on Android 14 (up to twice). */
    @Config(fontScale = LARGER_TYPE)
    @Test
    fun largerTypeIsDrawnAsRecorded() = assertDrawnAsRecorded(listOf("light" to false), "type-130-")

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE)
    @Test
    fun largestTypeOnAndroid14IsDrawnAsRecorded() =
        assertDrawnAsRecorded(listOf("light" to false), "type-200-android-14-")

    /** What the row says, in order: the name in capitals, the ticker, the rank and the price (as Formats writes it). */
    @Test fun theRowSaysTheNameTheTickerTheRankAndThePrice() {
        val said = SCENES.associate { shown ->
            val page = show(shown, AuroraTheme.light())
            val row = rowBounds(page)
            shown.name to UiNodes.texts(page).filter { row.contains(it.bounds.centerX(), it.bounds.centerY()) }
                .map { it.value }
        }
        val price = Formats.unitPrice(PRICE)
        assertEquals(
            mapOf(
                "bitcoin" to listOf("BITCOIN", "BTC", "#1 по капитализации · цена $price"),
                "no rank" to listOf("BITCOIN", "BTC", "Цена $price"),
                "hidden" to listOf("BITCOIN", "BTC", "#1 по капитализации · цена ••••"),
                "long" to listOf(LONG_NAME.uppercase(), LONG_TICKER, "#1234 по капитализации · цена $price"),
                "no letter" to listOf("PLAIN", "PLN", "Цена $price"),
                "source" to listOf(
                    "BITCOIN", "BTC", "#1 по капитализации · цена $price", "Источник: CoinGecko · 12.12\u00A010:15",
                ),
                "source no time" to listOf("BITCOIN", "BTC", "Цена $price", "Источник: Binance"),
            ),
            said,
        )
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-bitcoin.png`. */
        const val FOLDER = "coin-hero"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val SIDE_DP = 16

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        const val PRICE = 68_400.0

        /** 12 December 2026, 10:15:30 UTC. */
        const val QUOTED_AT = 1_797_070_530_123L
        const val LONG_NAME = "Очень длинное название монеты"
        const val LONG_TICKER = "LONGTICKERCOIN2026"

        val SCENES = listOf(
            Scene("bitcoin", Portfolio.asset("bitcoin"), 1),
            Scene("no rank", Portfolio.asset("bitcoin"), null),
            Scene("hidden", Portfolio.asset("bitcoin"), 1, hidden = true),
            Scene("long", Portfolio.Asset("long-coin", LONG_TICKER, LONG_NAME, "L"), 1234),
            Scene("no letter", Portfolio.Asset("plain", "PLN", "Plain", null), null),
            Scene("source", Portfolio.asset("bitcoin"), 1, source = PriceSource.COINGECKO, quotedAt = QUOTED_AT),
            Scene("source no time", Portfolio.asset("bitcoin"), null, source = PriceSource.BINANCE),
        )
    }
}
