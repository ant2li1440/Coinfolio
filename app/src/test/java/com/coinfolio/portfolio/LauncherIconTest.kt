package com.coinfolio.portfolio

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.ContextThemeWrapper
import androidx.core.splashscreen.R as SplashScreenR
import java.io.File
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The app's icon: whole under any launcher's mask, in one colour where Android asks, the same in the store. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LauncherIconTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val icon get() = app.getDrawable(app.applicationInfo.icon) as AdaptiveIconDrawable

    /** [layers] of the 108 dp canvas, of which a launcher shows the middle 72: here the whole canvas or that middle. */
    private fun draw(size: Int, middle: Boolean, vararg layers: Drawable): Bitmap {
        val drawn = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val margin = if (middle) size / MARGIN_PART else 0
        for (layer in layers) {
            layer.setBounds(-margin, -margin, size + margin, size + margin)
            layer.draw(Canvas(drawn))
        }
        return drawn
    }

    private fun Bitmap.all(check: (x: Int, y: Int, colour: Int) -> Boolean) =
        (0 until height).all { y -> (0 until width).all { x -> check(x, y, getPixel(x, y)) } }

    @Test fun noLauncherCutsTheCase() {
        val centre = (CANVAS - 1) / 2.0
        val reach = CANVAS * SAFE_DP / CANVAS_DP / 2
        for (layer in listOf(icon.foreground, icon.monochrome!!)) {
            val drawn = draw(CANVAS, false, layer)
            assertTrue(drawn.all { x, y, c -> Color.alpha(c) <= SHADOW || hypot(x - centre, y - centre) <= reach })
            assertEquals(OPAQUE, Color.alpha(drawn.getPixel(CANVAS / 2, CANVAS / 2 + CANVAS / BELOW)))
        }
        assertTrue(draw(CANVAS, false, icon.background).all { _, _, c -> Color.alpha(c) == OPAQUE })
    }

    @Test fun theMarksOfOneColourAreWhiteAndNotASolidBlock() {
        for (mark in listOf(icon.monochrome!!, app.getDrawable(R.drawable.ic_stat_coinfolio)!!)) {
            val drawn = draw(CANVAS, false, mark)
            assertTrue(drawn.all { _, _, c -> Color.alpha(c) == 0 || c or (OPAQUE shl ALPHA_SHIFT) == Color.WHITE })
            assertEquals(0, Color.alpha(drawn.getPixel(0, 0)))
            assertTrue(!drawn.all { x, y, c -> x != CANVAS / 2 || y < CANVAS / 2 || Color.alpha(c) > 0 })
        }
    }

    private fun splash(): Int {
        val themed = ContextThemeWrapper(app, R.style.AppTheme_Starting)
        val value = TypedValue()
        assertTrue(themed.theme.resolveAttribute(SplashScreenR.attr.windowSplashScreenAnimatedIcon, value, false))
        return value.data
    }

    @Test fun theSplashShowsTheSameCase() = assertEquals(R.drawable.ic_launcher_foreground, splash())

    @Test
    @Config(sdk = [33], application = Application::class, qualifiers = "night")
    fun theDarkSplashShowsTheSameCase() = assertEquals(R.drawable.ic_launcher_foreground, splash())

    /** When the icon changes, the drawn files are kept beside the test results: put them in place of these. */
    @Test fun theStoreAndTheSiteShowThisIcon() {
        val files = mapOf(
            "store-icon" to "src/main/play/listings/en-US/graphics/icon/1.png",
            "site-icon" to "../site/icon.png",
        )
        val kept = files.mapNotNull { (name, path) ->
            val there = BitmapFactory.decodeFile(File(path).path)
            DrawnPictures.keepIfDifferent(name, there, draw(there.width, true, icon.background, icon.foreground))
        }
        assertEquals(emptyList<File>(), kept)
    }

    private companion object {
        const val CANVAS = 432
        const val CANVAS_DP = 108.0
        const val SAFE_DP = 66.0
        const val MARGIN_PART = 4
        const val BELOW = 6
        const val OPAQUE = 255
        const val ALPHA_SHIFT = 24

        /** The soft shadow may fade under a mask's edge. */
        const val SHADOW = 60
    }
}
