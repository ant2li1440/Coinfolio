package com.coinfolio.portfolio

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Each bottom tab comes back where it was scrolled to; a restore that has not been drawn yet still counts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h640dp")
class TabMemoryTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val root = FrameLayout(activity).also { activity.setContentView(it) }
    private val tabs = TabMemory()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun show(view: View) {
        root.removeAllViews()
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        layout()
    }

    private fun layout() {
        root.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 720, 1280)
        idle()
    }

    private fun page(): ScrollView = ScrollView(activity).apply {
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            repeat(60) { addView(TextView(activity).apply { text = "row $it"; height = 100 }) }
        }, ViewGroup.LayoutParams(-1, -2))
    }

    /** A list of 300 rows after an empty column. */
    private fun list(): RowsList = LazyRows(activity, LinearLayout(activity), 0) { _, _ -> }.apply {
        setRows(300, BlankRows.of(ROW_DP), 0)
    }

    private fun draw(view: View) {
        view.viewTreeObserver.dispatchOnPreDraw()
        idle()
    }

    @Test fun aScrolledPageIsKeptOnlyWhenItsContentWasReady() {
        val scroll = page()
        show(scroll)
        scroll.scrollTo(0, 900)
        tabs.remember("settings", null, scroll)
        assertNull("Not drawn with content yet", tabs.saved("settings"))
        tabs.drawn(true)
        tabs.remember("settings", null, scroll)
        assertArrayEquals(intArrayOf(0, 0, 900), tabs.saved("settings"))
        tabs.remember(null, null, scroll)
        assertArrayEquals("Not a tab: nothing changes", intArrayOf(0, 0, 900), tabs.saved("settings"))
    }

    @Test fun aComposeTabIsKeptAsFarAsItsColumnIsScrolled() {
        val column = ScrollState(640)
        tabs.remember("settings", column)
        assertNull("Not drawn with content yet", tabs.saved("settings"))
        tabs.drawn(true)
        tabs.remember("settings", column)
        assertArrayEquals(intArrayOf(0, 0, 640), tabs.saved("settings"))
        tabs.remember(null, ScrollState(80))
        assertArrayEquals("Not a tab: nothing changes", intArrayOf(0, 0, 640), tabs.saved("settings"))
    }

    @Test fun aNewPageScrollsToTheSavedPlaceOnItsFirstFrame() {
        val scroll = page()
        show(scroll)
        tabs.restore(intArrayOf(0, 0, 700), null, scroll)
        assertEquals(0, scroll.scrollY)
        tabs.drawn(true)
        tabs.remember("settings", null, scroll)
        assertArrayEquals("A pending restore counts as the tab's position",
            intArrayOf(0, 0, 700), tabs.saved("settings"))
        assertArrayEquals(intArrayOf(0, 0, 700), tabs.current(null, scroll))
        draw(scroll)
        assertEquals(700, scroll.scrollY)
        assertArrayEquals(intArrayOf(0, 0, 700), tabs.current(null, scroll))
    }

    @Test fun aListComesBackToItsFirstVisibleRow() {
        val rows = list()
        show(rows.view())
        tabs.restore(intArrayOf(30, 0, 0), rows, ScrollView(activity))
        layout()
        draw(rows.view())
        // Off touch mode Robolectric lays the row out as a selection, not always at the top: it is on screen.
        assertTrue("row 30 is shown", 30 in rows.firstShown()..rows.lastShown())
        tabs.drawn(true)
        tabs.remember("portfolio", rows, ScrollView(activity))
        assertEquals(rows.firstShown(), tabs.saved("portfolio")!![0])
    }

    @Test fun anotherAccountForgetsPositionsUnlessTheyAreBeingRestored() {
        tabs.positions.putIntArray("portfolio", intArrayOf(5, 0, 0))
        tabs.reset(true)
        assertArrayEquals(intArrayOf(5, 0, 0), tabs.saved("portfolio"))
        tabs.reset(false)
        assertNull(tabs.saved("portfolio"))
    }

    private companion object {
        /** A row's height in the list, about as a coin row's. */
        const val ROW_DP = 40
    }
}
