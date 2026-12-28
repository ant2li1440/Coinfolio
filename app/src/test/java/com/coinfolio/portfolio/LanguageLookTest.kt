package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.HistoryScreen.Page
import com.coinfolio.portfolio.ui.analytics.AnalyticsTabs
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pages in the languages that change them most, pixel for pixel as the window shows them: in Hebrew and Arabic
 * mirrored whole (the tabs, the tables' columns, the arrows, the risk scale, the header picture) but for the charts,
 * where time runs from left to right, and the amounts, whose signs stay before them; in German with its longer words;
 * in Hindi with letters drawn together; in Japanese without spaces. Coins' logos are not loaded (the loader is
 * closed), so a coin's sign is its letter, as before a logo comes. Recorded in languages/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class LanguageLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val screen = HistoryScreen { compose.mainClock.advanceTimeByFrame() }

    @After fun stop() = screen.stop()

    /** Runs what is due, with the clock moved on so a page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun start(language: Language) {
        screen.start("light", language)
        // A logo fetched from the network would come at any time.
        (screen.fixture.get("logos") as CoinLogoLoader).close()
        // The header picture is another at each launch: always the same one here.
        LivingArt.setMode(screen.fixture.activity, LivingArt.MODE_FIXED)
    }

    private fun section(name: String) {
        screen.fixture.set("selectedCoinId", null)
        screen.fixture.set("selectedSection", name)
        screen.fixture.invoke("render")
        settle()
    }

    private fun analytics(tab: Int) {
        screen.tab = tab
        screen.open(Page.ANALYTICS, null, emptyMap(), false, ::settle)
    }

    private fun coin() = screen.open(Page.COIN, HistoryScreen.COIN, emptyMap(), false, ::settle)

    private fun home() = screen.open(Page.HOME, null, emptyMap(), false, ::settle)

    /** The window as it is, held against the picture recorded as [name]: what is wrong, or null. */
    private fun compare(name: String): String? {
        val root = screen.fixture.activity.window.decorView
        val drawn = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(drawn))
        System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let { out ->
            FileOutputStream(File(out, "$name.png")).use { drawn.compress(Bitmap.CompressFormat.PNG, FULL, it) }
        }
        val recorded = javaClass.classLoader!!.getResourceAsStream("languages/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("LanguageLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    /** What is wrong with the [pages] of [language], each opened and compared. */
    private fun faults(language: Language, vararg pages: Pair<String, () -> Unit>): List<String> {
        start(language)
        return pages.mapNotNull { (name, open) ->
            open()
            compare("${language.code}-$name")
        }
    }

    @Test fun hebrewIsMirrored() {
        val wrong = faults(Language.HE, "home" to ::home, "coins" to { analytics(AnalyticsTabs.COINS) })
        assertEquals(emptyList<String>(), wrong)
    }

    @Test fun arabicIsMirrored() {
        val wrong = faults(
            Language.AR,
            "coin" to ::coin,
            "purchases" to { section("purchases") },
            "insights" to { section("insights") },
        )
        assertEquals(emptyList<String>(), wrong)
    }

    @Test fun otherLanguagesHaveTheirWords() {
        val wrong = faults(Language.DE, "home" to ::home) + faults(Language.HI, "coin" to ::coin) +
            faults(Language.JA, "overview" to { analytics(AnalyticsTabs.OVERVIEW) })
        assertEquals(emptyList<String>(), wrong)
    }

    private companion object {
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val FULL = 100
    }
}
