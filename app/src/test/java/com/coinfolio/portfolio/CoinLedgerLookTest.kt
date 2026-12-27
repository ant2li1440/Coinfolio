package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.data.Estimate
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.HeldRecords
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.asset.AssetColors
import com.coinfolio.portfolio.ui.asset.AssetTab
import com.coinfolio.portfolio.ui.asset.AssetUiState
import com.coinfolio.portfolio.ui.asset.AssetViewModel
import com.coinfolio.portfolio.ui.asset.Ledger
import com.coinfolio.portfolio.ui.asset.Symbols
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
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
 * «Операции» of a coin whose records are in part worked out of the exchanges' histories, pixel for pixel as the
 * screen shows it: over the lines, what the lines that name an exchange are; a sale the app estimated (the ether
 * left OKX with no trade), a purchase it estimated (the ether were on Bybit when it was first read), a purchase
 * Bybit's history tells, each with its exchange after the date, and a purchase written down by hand, as ever.
 * In the light theme in Russian and the dark one in English. Recorded in coin-ledger/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class CoinLedgerLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()

    @Before fun dollars() {
        Formats.currency = "USD"
        Formats.rounded = false
    }

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
        AppLanguage.use(false)
    }

    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * The ether's operations: one purchase of the user's own, and what Bybit and OKX add: a trade, two estimates,
     * and an estimate the user has corrected.
     */
    private fun operations(): AssetUiState {
        val own = Portfolio.Purchase("own", "ethereum", 1.0, 2_000.0, "2026-01-10", 2_000.0)
        val traded = Portfolio.Purchase("trade", "ethereum", 0.5, 3_000.0, "2026-02-01", 1_500.0)
        val seen = Portfolio.Purchase("seen", "ethereum", 2.0, 3_000.0, "2026-03-05", 6_000.0)
        val left = Portfolio.BalanceOperation.sale("left", "ethereum", 1.0, 3_100.0, 3_100.0, "2026-04-01", "")
        val fixed = Portfolio.Purchase("fixed", "ethereum", 0.25, 1_800.0, "2025-11-20", 450.0)
        val sources = mapOf("trade" to Exchanges.BYBIT, "seen" to Exchanges.BYBIT, "left" to Exchanges.OKX,
            "fixed" to Exchanges.OKX)
        val held = HeldRecords(listOf(fixed, traded, seen), listOf(left), setOf("seen", "left"), sources = sources,
            corrected = mapOf("fixed" to Estimate("2026-02-14", 2_900.0)))
        val buys = listOf(own, fixed, traded, seen)
        val holding = Portfolio.holdings(buys, held.operations).single()
        val model = AssetViewModel(SavedStateHandle())
        model.tab = AssetTab.OPERATIONS
        model.show("ethereum", holding, PRICE, holding.quantity * PRICE, buys, held.operations, Symbols { "ETH" },
            false, true, held = held)
        return model.state.value
    }

    /** The operations on a page of [palette], between the page's sides, as the screen shows them. */
    private fun show(palette: AuroraTheme.Palette): Bitmap {
        val state = operations()
        val view = ComposeView(activity).apply {
            setContent {
                Column(Modifier.fillMaxWidth().background(Color(palette.background)).padding(horizontal = SIDE_DP.dp)) {
                    Ledger(state, AssetColors.from(palette), {}, {})
                }
            }
        }
        val wrap = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        activity.setContentView(view, wrap)
        settle()
        val screen = drawn(activity.window.decorView)
        val place = IntArray(2).also(view::getLocationInWindow)
        return Bitmap.createBitmap(screen, place[0], place[1], view.width, view.height)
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

    /** Draws the operations in [look] and holds them against the recorded picture: what is wrong, or null. */
    private fun compare(look: String, out: File?): String? {
        AppLanguage.use(look.endsWith("-en"))
        val shown = show(if (look.startsWith("dark")) AuroraTheme.dark() else AuroraTheme.light())
        out?.let { dir -> FileOutputStream(File(dir, "$look.png")).use { shown.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$look.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$look: not recorded"
        val kept = DrawnPictures.keepIfDifferent("CoinLedgerLookTest-$look", recorded, shown)
        return if (kept == null) null else "$look: drawn differently"
    }

    @Test fun theOperationsAreDrawnAsRecorded() {
        // A look not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to coin-ledger/.
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        assertEquals("Looks not drawn as recorded", emptyList<String>(), LOOKS.mapNotNull { compare(it, out) })
    }

    private companion object {
        /** Where the pictures are recorded: one for each look, as `light-ru.png`. */
        const val FOLDER = "coin-ledger"
        val LOOKS = listOf("light-ru", "dark-en")
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val SIDE_DP = 16
        const val PRICE = 3_140.0
    }
}
