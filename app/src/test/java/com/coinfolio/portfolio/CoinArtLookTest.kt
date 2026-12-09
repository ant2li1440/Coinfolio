package com.coinfolio.portfolio

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.asset.AssetViewModel
import com.coinfolio.portfolio.ui.asset.COIN_HERO_TAG
import com.coinfolio.portfolio.ui.asset.COIN_VALUE_TAG
import com.coinfolio.portfolio.ui.kit.EyeLook
import com.coinfolio.portfolio.ui.kit.HeadingEye
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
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
 * The coin's artwork behind the top of its page (the row with the coin's names and sign, the gold line and the
 * value), in the light and dark themes: it lies at the end of the top, 55% of the screen wide and no higher than
 * the top, so it changes the page nowhere else and moves nothing; a screen reader passes over it; and the top
 * with it is drawn exactly as recorded in coin-art/, so the top can be drawn another way and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class CoinArtLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val model = AssetViewModel(SavedStateHandle())

    /** The same artwork each time, the first of the theme's, in Russian. */
    @Before fun fixed() {
        LivingArt.setMode(activity, LivingArt.MODE_FIXED)
        LivingArt.setFixed(activity, null)
        I18n.use(false)
    }

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** Bitcoin's page with no position, at [PRICE], first by market cap. */
    private fun page(kit: ViewKit) = CoinPage(activity, kit, object : CoinPage.Host {
        override fun amountsHidden() = false
        override fun ledgerReady() = true
        override fun asset(coin: String) = Portfolio.asset(coin)
        override fun holding(coin: String): Portfolio.Holding? = null
        override fun holdingValue(holding: Portfolio.Holding): Double? = null
        override fun quotes() = mapOf(COIN to PRICE)
        override fun ranks(): Map<String, Int> = mapOf(COIN to 1)
        override fun purchases() = emptyList<Portfolio.Purchase>()
        override fun operations() = emptyList<Portfolio.BalanceOperation>()
        override fun model() = model
        override fun eye() = HeadingEye(EyeLook(false, false, 0)) {}
        override fun back() = Unit
        override fun history(coin: String, title: String) = View(activity)
        override fun forms(): OperationForms = error("No forms on this page")
        override fun dialog() = AlertDialog.Builder(activity)
        override fun render() = Unit
    })

    /** Runs what is due, with the clock moved on so the page's motion and the artwork's fade end. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The page in [palette], with the artwork behind its top or ([art] false) without. */
    private fun show(palette: AuroraTheme.Palette, art: Boolean): View {
        LivingArt.setEnabled(activity, art)
        // No logos: the sign shows the coin's letter, as before a logo comes.
        val kit = ViewKit(activity, motion, CoinLogoLoader(activity).apply { close() }) { false }
            .apply { setPalette(palette) }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            setPadding(side(), 0, side(), 0)
        }
        activity.setContentView(content)
        page(kit).render(content, COIN)
        settle()
        return content
    }

    private fun px(dp: Int) = Math.round(dp * activity.resources.displayMetrics.density)

    private fun side() = (SIDE_DP * activity.resources.displayMetrics.density).toInt()

    /** The screen lines of the top of [page]: from 6dp above the row (its gap) to the bottom of the value. */
    private fun top(page: View): IntRange {
        val row = UiNodes.tagged(page, COIN_HERO_TAG).single()
        val value = UiNodes.tagged(page, COIN_VALUE_TAG).single()
        return row.top - px(ROW_TOP_DP) until value.bottom
    }

    /** The whole window, drawn as it is on screen. */
    private fun drawn(): Bitmap {
        val root = activity.window.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, root.width, root.height)
        shadowOf(Looper.getMainLooper()).idle()
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    private fun pixels(bitmap: Bitmap) = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    @Test fun theArtworkLiesAtTheEndOfTheTopAndNowhereElse() {
        for ((theme, palette) in THEMES) {
            val plain = show(palette, art = false)
            val lines = top(plain)
            val without = drawn()
            val shown = show(palette, art = true)
            assertEquals("$theme: the artwork moves nothing", lines, top(shown))
            val with = drawn()
            val width = activity.resources.displayMetrics.widthPixels
            val end = width - side()
            val room = Rect(end - Math.round(width * ART_SHARE), lines.first, end, lines.last + 1)
            val before = pixels(without)
            val after = pixels(with)
            var changed = 0
            val outside = mutableListOf<String>()
            for (i in after.indices) {
                if (after[i] == before[i]) continue
                changed++
                val x = i % with.width
                val y = i / with.width
                if (!room.contains(x, y) && outside.size < SHOWN) outside += "($x, $y)"
            }
            assertTrue("$theme: the artwork is drawn", changed > 0)
            assertEquals("$theme: changed outside $room", emptyList<String>(), outside)
        }
    }

    @Test fun aScreenReaderPassesOverTheArtwork() {
        for ((theme, palette) in THEMES) {
            val plain = show(palette, art = false)
            val controls = UiNodes.all(plain).map { it.description to it.bounds }
            val texts = UiNodes.texts(plain).map { it.value to it.bounds }
            val shown = show(palette, art = true)
            assertEquals("$theme: the same controls", controls, UiNodes.all(shown).map { it.description to it.bounds })
            assertEquals("$theme: the same texts", texts, UiNodes.texts(shown).map { it.value to it.bounds })
        }
    }

    @Test fun theTopWithItsArtworkIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, palette) in THEMES) {
            val lines = top(show(palette, art = true))
            val screen = drawn()
            val drawn = Bitmap.createBitmap(screen, 0, lines.first, screen.width, lines.last - lines.first + 1)
            out?.let { dir -> FileOutputStream(File(dir, "$theme.png")).use { drawn.compress(PNG, FULL, it) } }
            val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$theme.png")
                ?.use { BitmapFactory.decodeStream(it) }
            if (recorded == null) {
                wrong += "$theme: not recorded"
                continue
            }
            if (DrawnPictures.keepIfDifferent("CoinArtLookTest-$theme", recorded, drawn) != null) {
                wrong += "$theme: drawn differently"
            }
        }
        // A theme not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to coin-art/.
        assertEquals("Not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each theme, as `light.png`. */
        const val FOLDER = "coin-art"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val SIDE_DP = 16
        const val ROW_TOP_DP = 6

        /** The artwork is this share of the screen's width (CoinPage). */
        const val ART_SHARE = .55f

        /** How many stray pixels a failure lists. */
        const val SHOWN = 5

        const val COIN = "bitcoin"
        const val PRICE = 68_400.0
        val THEMES = listOf("light" to AuroraTheme.light(), "dark" to AuroraTheme.dark())
    }
}
