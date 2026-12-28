package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.HistoryScreen.Page
import com.coinfolio.portfolio.ui.analytics.AnalyticsTabs
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import org.junit.After
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The screenshots of the app's page in Google Play: 1080 x 1920, in every language, of a made-up portfolio. Drawn only
 * when STORE_OUT names a folder for them (docs/store-listing.md): <language>/1.jpg and so on; STORE_LANGUAGES can
 * name fewer languages.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w432dp-h768dp-400dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StorePicturesTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val screen = HistoryScreen { compose.mainClock.advanceTimeByFrame() }

    @After fun stop() = screen.stop()

    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun start(theme: String, language: Language) {
        screen.start(theme, language)
        (screen.fixture.get("logos") as CoinLogoLoader).close()
        (screen.fixture.get("otherAssets") as MutableList<*>).clear()
        header(if (theme == "dark") "hero_dark_3" else "hero_light_5")
    }

    /** The same header picture in every language: the one named [name]. */
    private fun header(name: String) {
        LivingArt.setMode(screen.fixture.activity, LivingArt.MODE_FIXED)
        val picture = HeroArt.all().single { it.name == name }
        val key = "${name.removePrefix("hero_").first()}/${LivingArt.MODE_FIXED}/0"
        HeroArt::class.java.getDeclaredField("chosen").apply { isAccessible = true }.set(HeroArt, key to picture)
    }

    private fun keep(folder: File, number: Int) {
        val root = screen.fixture.activity.window.decorView
        val drawn = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(drawn))
        folder.mkdirs()
        FileOutputStream(File(folder, "$number.jpg")).use { drawn.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
    }

    @Test fun drawsThePicturesOfTheStore() {
        val out = System.getenv("STORE_OUT")
        Assume.assumeTrue(!out.isNullOrEmpty())
        val asked = System.getenv("STORE_LANGUAGES")?.split(",")
        for (language in Language.entries.filter { asked == null || it.code in asked }) {
            val folder = File(out!!, language.code)
            start("light", language)
            screen.open(Page.HOME, null, emptyMap(), false, ::settle)
            keep(folder, 1)
            for ((number, tab) in listOf(2 to AnalyticsTabs.OVERVIEW, 3 to AnalyticsTabs.DYNAMICS)) {
                screen.tab = tab
                screen.open(Page.ANALYTICS, null, emptyMap(), false, ::settle)
                keep(folder, number)
            }
            screen.open(Page.COIN, HistoryScreen.COIN, emptyMap(), false, ::settle)
            keep(folder, 4)
            start("dark", language)
            screen.open(Page.HOME, null, emptyMap(), false, ::settle)
            keep(folder, 5)
            screen.tab = AnalyticsTabs.COMPOSITION
            screen.open(Page.ANALYTICS, null, emptyMap(), false, ::settle)
            keep(folder, 6)
        }
    }

    private companion object {
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val QUALITY = 88
    }
}
