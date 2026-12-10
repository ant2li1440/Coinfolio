package com.coinfolio.portfolio

import android.os.Looper
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.kit.KitFormLineView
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
 * A line of a dialog or form that changes as it is used (KitFormLineView: what a search is doing, what is wrong): it
 * says what it was last given, translated, and nothing at first or for null, a line high all the while, as its
 * TextView was. A polite line is said by a screen reader as it changes (a live region); another is not.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // text measured as on a device
class KitFormLineTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()

    @Before fun russian() = I18n.use(false)

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        I18n.use(false)
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** A line as the forms make one (12sp, not bold), alone in a column of a form, on screen. */
    private fun line(): KitFormLineView {
        val line = KitFormLineView(activity, LINE_SP, INK, false)
        activity.setContentView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(line)
        })
        shown()
        return line
    }

    /** Lets Compose show the line's last change: it shows one on its next frame. */
    private fun shown() {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    private fun said(line: KitFormLineView): List<String> = UiNodes.texts(line).map { it.value }

    /** How a screen reader is told of a change of the line's text: its live region, or null for none. */
    private fun live(line: KitFormLineView): LiveRegionMode? {
        val regions = mutableListOf<LiveRegionMode?>()
        UiNodes.walk(line, { _, node ->
            if (node.config.contains(SemanticsProperties.Text)) {
                regions += node.config.getOrNull(SemanticsProperties.LiveRegion)
            }
        }) { }
        return regions.single()
    }

    @Test fun aLineSaysWhatItWasLastGivenAndNothingAtFirst() {
        val line = line()
        assertEquals(emptyList<String>(), said(line))
        assertEquals("", line.getText())
        val empty = line.height
        assertTrue("A line high while it says nothing", empty > 0)
        line.setText("Ищем монеты…")
        shown()
        assertEquals(listOf("Ищем монеты…"), said(line))
        assertEquals("Ищем монеты…", line.getText())
        assertEquals("As high as while it said nothing", empty, line.height)
        line.setText(null)
        shown()
        assertEquals(emptyList<String>(), said(line))
        assertEquals("", line.getText())
        assertEquals(empty, line.height)
    }

    @Test fun inEnglishALineSaysItInEnglish() {
        I18n.use(true)
        val line = line()
        line.setText("Ищем монеты…")
        shown()
        assertEquals(listOf("Searching coins…"), said(line))
        assertEquals("What it was given stays as it was", "Ищем монеты…", line.getText())
    }

    @Test fun onlyAPoliteLineIsSaidAsItChanges() {
        val line = line()
        line.setText("Проверьте числа.")
        shown()
        assertEquals(null, live(line))
        line.setPolite(true)
        shown()
        assertEquals(LiveRegionMode.Polite, live(line))
    }

    private companion object {
        const val LINE_SP = 12
        const val INK = 0xff1d1b19.toInt()
    }
}
