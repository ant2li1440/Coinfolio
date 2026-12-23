package com.coinfolio.portfolio

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.domain.Portfolio
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.function.BooleanSupplier
import java.util.function.Consumer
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
import org.robolectric.shadows.ShadowDialog

/**
 * A coin on «Выберите монету» (CoinPicker.choose) whose logo has come: the logo is drawn on the coin's sign, and the
 * row is still listed and said as one, by what a tap on it does and the coin's name, ticker and id; a screen reader
 * does not hear the logo after it. The logos come from the loader's cache on disk, as after a download, so no network
 * is needed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the logo's pixels can be found
class CoinChoiceLogoTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val logos = CoinLogoLoader(activity)
    private val kit = ViewKit(activity, motion, logos) { false }.apply { setPalette(AuroraTheme.light()) }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private val account = AccountSession(activity) { null }

    private val picker = CoinPicker(activity, kit, object : CoinPicker.Host {
        override fun session() = BooleanSupplier { true }
        override fun sessionScope() = account.scope()
        override fun canSave() = true
        override fun assets(): List<Portfolio.Asset> = COINS.map { Portfolio.asset(it)!! }
        override fun customAssets() = LinkedHashMap<String, Portfolio.Asset>()
        override fun save(asset: Portfolio.Asset, answered: Consumer<String?>) = Unit
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun show(dialog: Dialog) = dialogs.show(dialog)
        override fun render() = Unit
    })

    @Before fun russian() = AppLanguage.use(false)

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        dialogs.dismissAll()
        compose.waitForIdleIfShown()
        logos.close()
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The page's window, drawn as it is on screen. */
    private fun drawn(root: View): Bitmap {
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(root.left, root.top, root.right, root.bottom)
        shadowOf(Looper.getMainLooper()).idle()
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    /** How many pixels of [picture] have the logo's colour. */
    private fun logoPixels(picture: Bitmap): Int {
        val pixels = IntArray(picture.width * picture.height)
        picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
        return pixels.count { it == LOGO }
    }

    /** What a screen reader says under [root]: each control's descriptions, those of its parts merged into it. */
    private fun heard(root: View): List<String> = mutableListOf<String>().also { out ->
        UiNodes.walk(root, { _, node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription)?.let { out += it }
        }, merging = true) { }
    }

    @Test fun aCoinWhoseLogoHasComeShowsItAndIsSaidAsBefore() {
        // The logos as the loader keeps them after a download: in its cache on disk.
        val cache = File(activity.cacheDir, "coinfolio-logos-v1").apply { mkdirs() }
        val logo = Bitmap.createBitmap(LOGO_PIXELS, LOGO_PIXELS, Bitmap.Config.ARGB_8888).apply { eraseColor(LOGO) }
        for (coin in COINS) {
            FileOutputStream(File(cache, "$coin.img")).use { logo.compress(Bitmap.CompressFormat.PNG, FULL, it) }
        }

        picker.choose {}
        val page = ShadowDialog.getLatestDialog()
        WindowFrames.drawAfterLayout(page.window!!)
        settle()
        val root = page.window!!.decorView
        // The loader reads its cache on a thread of its own, in real time.
        var waited = 0
        while (COINS.any { logos.cached(it) == null } && waited < WAIT_STEPS) {
            Thread.sleep(WAIT_MS)
            settle()
            waited++
        }
        assertEquals("The logos have come", emptyList<String>(), COINS.filter { logos.cached(it) == null })
        settle()

        // A disc 38dp across, of which a logo covers all: more than half of the square about it, for each coin.
        val disc = (DISC_DP * activity.resources.displayMetrics.density).toInt()
        val coloured = logoPixels(drawn(root))
        assertTrue("Both logos are drawn: $coloured", coloured > COINS.size * disc * disc / 2)
        assertEquals(COINS, UiCoinChoice.listed(root))
        val said = UiNodes.all(root).map { it.description }.filter { it.startsWith("Выбрать ") }
        assertEquals(listOf("Выбрать Bitcoin, BTC, ID bitcoin", "Выбрать Ethereum, ETH, ID ethereum"), said)
        assertEquals("No logo is said", emptyList<String>(), heard(root).filter { "Логотип" in it })
    }

    private companion object {
        val COINS = listOf("bitcoin", "ethereum")
        val LOGO = Color.rgb(255, 0, 255)
        const val LOGO_PIXELS = 64
        const val FULL = 100
        const val DISC_DP = 38

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val WAIT_MS = 50L
        const val WAIT_STEPS = 100
    }
}
