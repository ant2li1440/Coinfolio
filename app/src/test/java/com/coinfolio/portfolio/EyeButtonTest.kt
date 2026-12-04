package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The eye: its spoken label follows the state, a tap toggles, and a slash is drawn only while hidden. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)   // real drawing, so the pixels can be compared
class EyeButtonTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { hidden }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private var hidden = false
    private var taps = 0

    private fun eye(compact: Boolean = false) = EyeButton(activity, kit, motion, { hidden }, { taps++ }, compact)

    private fun pixels(eye: EyeButton): IntArray {
        eye.measure(0, 0)
        eye.layout(0, 0, 96, 96)
        val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        eye.draw(Canvas(bitmap))
        return IntArray(96 * 96).also { bitmap.getPixels(it, 0, 96, 0, 0, 96, 96) }
    }

    @Test fun theLabelSaysWhatATapWillDo() {
        assertEquals("Скрыть все суммы", eye().contentDescription)
        hidden = true
        assertEquals("Показать все суммы", eye().contentDescription)
    }

    @Test fun aTapRunsTheToggleAndTheButtonIsLargeEnough() {
        val eye = eye()
        eye.performClick()
        eye.performClick()
        assertEquals(2, taps)
        assertEquals(kit.dp(48), eye.minimumWidth)
        assertEquals(kit.dp(48), eye.minimumHeight)
    }

    @Test fun theSlashIsDrawnOnlyWhileHidden() {
        val open = pixels(eye())
        assertTrue("The open eye is drawn", open.any { it != 0 })
        hidden = true
        val closed = pixels(eye())
        assertNotEquals(open.toList(), closed.toList())
    }
}
