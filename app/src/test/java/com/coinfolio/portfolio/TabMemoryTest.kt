package com.coinfolio.portfolio

import android.os.Looper
import android.view.View
import android.widget.FrameLayout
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

    /** A list of 300 rows under no parts of a page. */
    private fun list(): RowsList = rowsOnPage(activity).apply {
        setRows(300, BlankRows.of(ROW_DP), 0)
    }

    private fun draw(view: View) {
        view.viewTreeObserver.dispatchOnPreDraw()
        idle()
    }

    /**
     * A page kept as a list scrolled within its first item (the page's parts) and shown as one column is as far
     * down as the list was; kept as a column, it is where the column was.
     */
    @Test fun aPageKeptAsAListIsShownAsAColumnAsFarDown() {
        assertEquals(150, TabMemory.columnTop(intArrayOf(0, -150, 0)))
        assertEquals("Kept as a column", 640, TabMemory.columnTop(intArrayOf(0, 0, 640)))
        assertEquals("At its top", 0, TabMemory.columnTop(intArrayOf(0, 0, 0)))
        assertEquals("Among the rows: a column has none", 0, TabMemory.columnTop(intArrayOf(7, -30, 0)))
    }

    /** A page kept as a column and shown as a list is as far down its first item; kept as a list, where it was. */
    @Test fun aPageKeptAsAColumnIsShownAsAListAsFarDown() {
        assertArrayEquals(intArrayOf(0, -150, 0), TabMemory.listPlace(intArrayOf(0, 0, 150)))
        assertArrayEquals("Kept as a list", intArrayOf(7, -30, 0), TabMemory.listPlace(intArrayOf(7, -30, 0)))
        assertArrayEquals("At its top", intArrayOf(0, 0, 0), TabMemory.listPlace(intArrayOf(0, 0, 0)))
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

    @Test fun aListIsKeptOnlyWhenItsContentWasReady() {
        val rows = list()
        show(rows.view())
        rows.showAt(40, 0)
        layout()
        tabs.remember("portfolio", rows)
        assertNull("Not drawn with content yet", tabs.saved("portfolio"))
        tabs.drawn(true)
        tabs.remember("portfolio", rows)
        assertEquals(rows.firstShown(), tabs.saved("portfolio")!![0])
        val kept = tabs.saved("portfolio")
        tabs.remember(null, rows)
        assertArrayEquals("Not a tab: nothing changes", kept, tabs.saved("portfolio"))
    }

    @Test fun aListRestoreNotDrawnYetCountsAsTheTabsPosition() {
        val rows = list()
        show(rows.view())
        tabs.restore(intArrayOf(30, 0, 0), rows)
        tabs.drawn(true)
        tabs.remember("portfolio", rows)
        assertArrayEquals("A pending restore counts as the tab's position",
            intArrayOf(30, 0, 0), tabs.saved("portfolio"))
        assertArrayEquals(intArrayOf(30, 0, 0), tabs.current(rows))
        layout()
        draw(rows.view())
        assertArrayEquals("Drawn: where the list is now",
            intArrayOf(rows.firstShown(), rows.firstTop(), 0), tabs.current(rows))
    }

    @Test fun aListComesBackToItsFirstVisibleRow() {
        val rows = list()
        show(rows.view())
        tabs.restore(intArrayOf(30, 0, 0), rows)
        layout()
        draw(rows.view())
        // Off touch mode Robolectric lays the row out as a selection, not always at the top: it is on screen.
        assertTrue("row 30 is shown", 30 in rows.firstShown()..rows.lastShown())
        tabs.drawn(true)
        tabs.remember("portfolio", rows)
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
