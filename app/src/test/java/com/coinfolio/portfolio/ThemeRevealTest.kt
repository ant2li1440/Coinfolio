package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Insets
import android.graphics.Rect
import android.os.Looper
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.kit.PageView
import com.coinfolio.portfolio.ui.nav.PageRoute
import java.time.Duration
import kotlin.math.roundToInt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import org.robolectric.shadows.ShadowChoreographer

/**
 * A change of theme, as AuroraMotion shows it: the screen before the change is kept, and the new theme spreads over
 * it in a circle growing from the sun/moon button until it covers the screen, the strip under the status bar too;
 * then the old screen is gone. Put at rest, or with another page shown, the new theme is all there is at once; without
 * motion nothing is kept.
 *
 * The screen is the app's shell (ScreenFrame), kept clear of a status bar as the window's insets tell it; the theme is
 * the shell's background, a dark one changed to a light one. Only the shell is drawn, over nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w320dp-h480dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the old screen and the circle in it can be seen
class ThemeRevealTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val theme = AuroraTheme.palette(activity)
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }.apply { setPalette(theme) }
    private val frame = ScreenFrame(activity, kit, motion, object : ScreenFrame.Host {
        override fun navigate(section: String) = Unit
        override fun addPurchase() = Unit
        override fun refreshPrices() = Unit
        override fun home() = false
        override fun scrolling() = Unit
    })
    private lateinit var shell: PageView

    @Before fun start() {
        motion.start()
        frame.begin(theme, false, false, PageRoute.START)
        frame.attach(theme, false, null)
        frame.showColumn(listOf(BlankPart(PART_DP, PART)), false, 0)
        shell = frame.shell()!!
        // The window's insets: a status bar over the top of the screen, which the shell keeps clear of.
        shell.dispatchApplyWindowInsets(
            WindowInsets.Builder().setSystemWindowInsets(Insets.of(0, px(STATUS_DP), 0, 0)).build(),
        )
        shell.setBackgroundColor(OLD)
        idle()
    }

    @After fun close() {
        // First the choreographer runs again and a frame comes: a frame asked for while it was paused holds back
        // what is queued after it, and waiting for Compose to be idle would wait for ever.
        ShadowChoreographer.setPaused(false)
        motion.stop()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS))
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    private fun px(dp: Int) = (dp * activity.resources.displayMetrics.density).roundToInt()

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Frames for [millis] ms: the main looper's clock and Compose's go on together. */
    private fun run(millis: Long) {
        repeat((millis / FRAME_MS).toInt()) {
            compose.mainClock.advanceTimeBy(FRAME_MS)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS))
        }
    }

    /** The sun/moon button's place on the shell: 48dp square at the top end, under the status bar. */
    private fun button() = Rect(shell.width - px(BUTTON_DP), px(STATUS_DP), shell.width, px(STATUS_DP + BUTTON_DP))

    /**
     * The shell as drawn now, over nothing. It is drawn twice and the second picture kept: a Compose view brings what
     * it shows up to date when it is drawn.
     */
    private fun picture(): Bitmap {
        fun draw() = Bitmap.createBitmap(shell.width, shell.height, Bitmap.Config.ARGB_8888)
            .also { shell.draw(Canvas(it)) }
        draw()
        return draw()
    }

    /** The colours drawn now at the button, in the strip under the status bar far from it, and far down the screen. */
    private fun seen(): Triple<Int, Int, Int> {
        val shot = picture()
        val place = button()
        return Triple(
            shot.getPixel(place.centerX(), place.centerY()),
            shot.getPixel(px(EDGE_DP), px(STATUS_DP) / 2),
            shot.getPixel(px(EDGE_DP), shell.height - px(EDGE_DP)),
        )
    }

    /**
     * The theme changes: the screen before it is kept, the new one is the shell's background, and spreads over it. The
     * choreographer is paused first, so that its frames come only as [run] moves the clock on: running, it would draw
     * a frame as soon as one is asked for, a millisecond on each, and the whole reveal at the next idle.
     */
    private fun changeTheme() {
        ShadowChoreographer.setPaused(true)
        val reveal = motion.captureTheme(shell, shell, button())
        assertNotNull("The screen before the change is kept", reveal)
        shell.setBackgroundColor(NEW)
        motion.revealTheme(shell, reveal!!)
        reveal.release()
    }

    @Test fun theNewThemeSpreadsFromTheButtonOverTheOldScreenStatusBarStripAndAll() {
        val reveal = motion.captureTheme(shell, shell, button())!!
        assertEquals("From the middle of the button: across", button().exactCenterX(), reveal.x, HALF_PIXEL)
        assertEquals("down", button().exactCenterY(), reveal.y, HALF_PIXEL)
        reveal.release()
        changeTheme()
        assertTrue(motion.revealingTheme())
        assertEquals("At first the old screen is all there is", Triple(OLD, OLD, OLD), seen())
        run(EARLY_MS)
        assertEquals("Soon the new theme is round the button, the old screen elsewhere", Triple(NEW, OLD, OLD), seen())
        run(LATER_MS)
        assertEquals("Later it has reached the status bar's strip, not the far corner", Triple(NEW, NEW, OLD), seen())
        assertTrue(motion.revealingTheme())
        run(REST_MS)
        assertFalse("Then the old screen is gone", motion.revealingTheme())
        assertEquals(Triple(NEW, NEW, NEW), seen())
    }

    @Test fun aRevealPutAtRestShowsTheNewThemeAtOnce() {
        changeTheme()
        run(EARLY_MS)
        motion.settle()
        assertFalse(motion.revealingTheme())
        assertEquals(Triple(NEW, NEW, NEW), seen())
    }

    /** Another page shown (ScreenRenderer): the old screen is not drawn over it. */
    @Test fun aRevealEndsWhenAnotherPageIsShown() {
        changeTheme()
        run(EARLY_MS)
        motion.finishTheme()
        assertFalse(motion.revealingTheme())
        assertEquals(Triple(NEW, NEW, NEW), seen())
    }

    @Test fun withoutMotionTheScreenBeforeTheChangeIsNotKept() {
        motion.setEnabled(false)
        assertNull(motion.captureTheme(shell, shell, button()))
        assertFalse(motion.revealingTheme())
    }

    private companion object {
        const val FRAME_MS = 16L

        /** The reveal takes 380 ms, fast at first: early in it, later in it, and enough to see it end. */
        const val EARLY_MS = 48L
        const val LATER_MS = 208L
        const val REST_MS = 400L

        const val STATUS_DP = 24
        const val BUTTON_DP = 48

        /** How far in from the screen's edges the old screen is looked for. */
        const val EDGE_DP = 2
        const val PART_DP = 200
        const val PART = "reveal.part"
        const val HALF_PIXEL = .5f

        val OLD = 0xff101418.toInt()
        val NEW = 0xfff4f1ea.toInt()
    }
}
