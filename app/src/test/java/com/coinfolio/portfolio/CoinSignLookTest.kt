package com.coinfolio.portfolio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.kit.KitAssetRow
import com.coinfolio.portfolio.ui.kit.KitCoinSign
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
 * A coin's sign outside the home rows, pixel for pixel as the screen shows it: on the coin page (64dp), in the
 * purchase form (38dp), and in the rows that name a coin, 36dp with the coin's name beside it: in the list of coins of
 * «Выберите монету» and in the trade forms (KitAssetRow; recorded from the Spinner's rows of Views and from the forms'
 * rows of Views). Each drawn by Compose (KitCoinSign) in a view of its own, as the screens draw it.
 * The coin's letter on its disc while there is no logo, «◈» for a coin with none; once the logo is loaded, the logo
 * alone over the whole disc, said as «Логотип …». Recorded in coin-signs/, so the sign can be drawn another way (by
 * Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class CoinSignLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))

    /** A place a sign is shown: what [make] builds with the kit, in the activity. */
    private class Scene(val name: String, val make: (ViewKit, Context) -> View)

    /** In Russian, as the app starts: the logo is said «Логотип …». */
    @Before fun russian() = AppLanguage.use(false)

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** What [scene] builds, with its logos from [logos], on a page of [palette]. */
    private fun shown(scene: Scene, palette: AuroraTheme.Palette, logos: CoinLogoLoader): View {
        val kit = ViewKit(activity, motion, logos) { false }.apply { setPalette(palette) }
        val page = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            val side = (SIDE_DP * resources.displayMetrics.density).toInt()
            setPadding(side, side, side, 0)
        }
        activity.setContentView(page)
        val shown = scene.make(kit, activity)
        page.addView(shown)
        settle()
        return shown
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

    /** Draws [scene] and holds it against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, scene: Scene, palette: AuroraTheme.Palette, out: File?): String? {
        val shown = shown(scene, palette, CoinLogoLoader(activity).apply { close() })
        val screen = drawn()
        val at = IntArray(2).also { shown.getLocationOnScreen(it) }
        val drawn = Bitmap.createBitmap(screen, at[0], at[1], shown.width, shown.height)
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("CoinSignLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everySignIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for (theme in THEMES) {
            val palette = if (theme == "dark") AuroraTheme.dark() else AuroraTheme.light()
            for (scene in SCENES) {
                val name = "$theme-${scene.name.replace(' ', '-')}"
                compare(name, scene, palette, out)?.let { wrong += it }
            }
        }
        // A sign not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to coin-signs/.
        assertEquals("Signs not drawn as recorded", emptyList<String>(), wrong)
    }

    /** Where [picture] has the logo's colour, or null when it has none. */
    private fun logoBounds(picture: Bitmap): Rect? {
        var bounds: Rect? = null
        for (y in 0 until picture.height) for (x in 0 until picture.width) {
            if (picture.getPixel(x, y) != LOGO) continue
            bounds = bounds?.apply { union(x, y) } ?: Rect(x, y, x + 1, y + 1)
        }
        return bounds?.apply { right += 1; bottom += 1 }
    }

    /**
     * Bitcoin's sign in [scene] with its logo loaded: the logo is said and covers the whole disc of [discDp]
     * (every pixel inside it has the logo's colour: the letter is gone).
     */
    private fun showsTheLogo(scene: Scene, discDp: Int) {
        val logos = CoinLogoLoader(activity)
        try {
            val shown = shown(scene, AuroraTheme.light(), logos)
            var waited = 0
            while ("Логотип Bitcoin" !in UiNodes.descriptions(shown) && waited < WAIT_STEPS) {
                Thread.sleep(STEP_MS)
                settle()
                waited++
            }
            assertTrue("${scene.name}: the logo is said", "Логотип Bitcoin" in UiNodes.descriptions(shown))
            val picture = drawn()
            val bounds = logoBounds(picture)
            assertNotNull("${scene.name}: the logo is drawn", bounds)
            val disc = (discDp * activity.resources.displayMetrics.density).toInt()
            assertTrue("${scene.name}: as wide as the disc: $bounds", bounds!!.width() in disc - EDGE..disc)
            assertTrue("${scene.name}: as tall as the disc: $bounds", bounds.height() in disc - EDGE..disc)
            val radius = bounds.width() / 2.0 - EDGE
            val (centerX, centerY) = bounds.exactCenterX() to bounds.exactCenterY()
            val covered = (bounds.top until bounds.bottom)
                .flatMap { y -> (bounds.left until bounds.right).map { x -> x to y } }
                .filter { (x, y) -> Math.hypot(x + .5 - centerX, y + .5 - centerY) <= radius }
            assertTrue(covered.isNotEmpty())
            assertEquals(emptyList<Pair<Int, Int>>(), covered.filter { (x, y) -> picture.getPixel(x, y) != LOGO })
        } finally {
            logos.close()
        }
    }

    @Test fun aLoadedLogoCoversTheWholeDiscAndIsSaid() {
        // The logo as the loader keeps it after a download: in its cache on disk, so no network is needed.
        val cache = File(activity.cacheDir, "coinfolio-logos-v1").apply { mkdirs() }
        val logo = Bitmap.createBitmap(LOGO_PIXELS, LOGO_PIXELS, Bitmap.Config.ARGB_8888).apply { eraseColor(LOGO) }
        FileOutputStream(File(cache, "bitcoin.img")).use { logo.compress(PNG, FULL, it) }
        showsTheLogo(SCENES[0], HERO_DP)
        showsTheLogo(SCENES[PICKER], ROW_DP)
    }

    @Test fun withoutALogoNoneIsSaid() {
        for (scene in listOf(SCENES[0], SCENES[PICKER])) {
            val shown = shown(scene, AuroraTheme.light(), CoinLogoLoader(activity).apply { close() })
            assertFalse(scene.name, "Логотип Bitcoin" in UiNodes.descriptions(shown))
            assertEquals(scene.name, null, logoBounds(drawn()))
        }
    }

    private companion object {
        /** Where the pictures are recorded: one for each place and theme, as `light-hero-bitcoin.png`. */
        const val FOLDER = "coin-signs"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 10
        const val STEP_MS = 50L
        const val WAIT_STEPS = 100
        const val SIDE_DP = 16

        val LOGO = Color.rgb(255, 0, 255)
        const val LOGO_PIXELS = 64
        const val EDGE = 3
        const val HERO_DP = 64
        const val FORM_DP = 38
        const val ROW_DP = 36

        val THEMES = listOf("light", "dark")

        val BITCOIN: Portfolio.Asset = Portfolio.asset("bitcoin")
        val ETHEREUM: Portfolio.Asset = Portfolio.asset("ethereum")

        /** A coin the app has no letter for: its sign shows «◈». */
        val UNMARKED = Portfolio.Asset("unmarked-coin", "UNM", "Unmarked", "")

        /** The index in [SCENES] of Bitcoin's row in the coin picker. */
        const val PICKER = 3

        val SCENES = listOf(
            Scene("hero bitcoin") { kit, context -> sign(kit, context, BITCOIN, HERO_DP) },
            Scene("form ethereum") { kit, context -> sign(kit, context, ETHEREUM, FORM_DP) },
            Scene("form unmarked") { kit, context -> sign(kit, context, UNMARKED, FORM_DP) },
            Scene("picker bitcoin") { kit, context -> assetRow(kit, context, BITCOIN, 15, false) },
            Scene("picker ethereum id") { kit, context -> assetRow(kit, context, ETHEREUM, 14, true) },
            Scene("trade unmarked") { kit, context -> assetRow(kit, context, UNMARKED, 17, false) },
        )

        /**
         * [coin]'s sign [size] dp across, as the coin page and the purchase form draw it (KitCoinSign), in a view of
         * its own as large as the sign.
         */
        fun sign(kit: ViewKit, context: Context, coin: Portfolio.Asset, size: Int): View = ComposeView(context).apply {
            layoutParams = LinearLayout.LayoutParams(kit.dp(size), kit.dp(size))
            setContent { KitCoinSign(kit.coinSign(coin), size) }
        }

        /**
         * A row naming a coin, as the list of coins of «Выберите монету» (CoinChoice) and the trade forms draw it
         * (KitAssetRow), in a view of its own: [coin]'s sign and its name at [size] sp, with its ID under it when
         * [showId].
         */
        fun assetRow(kit: ViewKit, context: Context, coin: Portfolio.Asset, size: Int, showId: Boolean): View =
            ComposeView(context).apply {
                setContent {
                    KitAssetRow(kit.coinSign(coin), ViewKit.assetTitle(coin, showId), size, kit.ink, ROW_PADDING)
                }
            }

        /** Above and below a row, as in a form and round the row the list of coins shows chosen. */
        val ROW_PADDING = PaddingValues(vertical = 6.dp)
    }
}
