package com.coinfolio.portfolio

import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AbsSpinner
import android.widget.ListView
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.toSize

/**
 * The drop-down lists of a window as a screen reader finds them, whether a list is a View (a Spinner) or drawn by
 * Compose: what the closed list shows, where it is, and its tap that opens it; then the open list, in a window of its
 * own over the others: its rows, what each says, where each is and its tap. Robolectric and device tests use it on the
 * main thread, so a drop-down list can move to Compose without rewriting them.
 */
object UiDropDowns {
    /** A closed drop-down list: the texts of the row it shows, where it is on screen and the View that holds it. */
    class DropDown(val shown: List<String>, val bounds: Rect, val holder: View, private val tap: () -> Boolean) {
        /** Taps the list as a person would, which opens it; true when it was handled. */
        fun open(): Boolean = tap()
    }

    /** A row of an open list: its texts and where it is on screen. */
    class Row(val texts: List<String>, val bounds: Rect, private val tap: () -> Boolean) {
        /** Taps the row as a screen reader does, which chooses it; true when it was handled. */
        fun click(): Boolean = tap()
    }

    /** An open list: its [rows] shown now, the top view of its [window] and where the window is on screen. */
    class OpenList(val rows: List<Row>, val window: View, val bounds: Rect) {
        /** Presses Back while the list is open, as a person would; true when its window handled it. */
        fun back(): Boolean {
            val down = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)
            val handled = window.dispatchKeyEvent(down)
            return window.dispatchKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP)) && handled
        }

        /**
         * Taps the screen just below the list, as a person taps what is under it: the list's window takes the touch
         * (it is modal), as on a device. True when it handled it.
         */
        fun tapBelow(): Boolean {
            val x = window.width / 2f
            val y = window.height + 1f
            val now = SystemClock.uptimeMillis()
            return listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).map { action ->
                val event = MotionEvent.obtain(now, now, action, x, y, 0)
                try {
                    window.dispatchTouchEvent(event)
                } finally {
                    event.recycle()
                }
            }.first()
        }
    }

    /** Every visible drop-down list under [root], in drawing order. */
    @JvmStatic fun all(root: View): List<DropDown> = mutableListOf<DropDown>().also { out ->
        UiNodes.walk(root, { owner, node ->
            if (node.config.getOrNull(SemanticsProperties.Role) != Role.DropdownList) return@walk
            val shown = node.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty()
            val tap = node.config.getOrNull(SemanticsActions.OnClick)?.action ?: { false }
            val holder = owner.view.parent as? View ?: owner.view
            out += DropDown(shown, UiNodes.onScreen(owner, node.boundsInRoot), holder, tap)
        }, merging = true) { view ->
            if (view is AbsSpinner) {
                val shown = view.selectedView?.let { row -> UiNodes.texts(row).map { it.value } }.orEmpty()
                out += DropDown(shown, UiNodes.screenBounds(view), view) { view.performClick() }
            }
        }
    }

    /** The only drop-down list under [root]; it fails when there is none or more than one. */
    @JvmStatic fun find(root: View): DropDown = all(root).single()

    /**
     * The list open over the others: of the top views of the windows on screen ([windows], bottom to top), the top
     * one that holds a list of rows (a View list), or is a pop-up (Compose's own, or the platform's) whose rows Compose
     * draws. Null when no list is open.
     */
    @JvmStatic fun open(windows: List<View>): OpenList? = windows.asReversed().firstNotNullOfOrNull { window ->
        if (!window.isAttachedToWindow) return@firstNotNullOfOrNull null
        val list = views(window).filterIsInstance<ListView>().firstOrNull()
        val rows = when {
            list != null -> rows(list)
            window.javaClass.name in POP_UPS && views(window).any { it is ViewRootForTest } -> composeRows(window)
            else -> null
        }
        rows?.let { OpenList(it, window, UiNodes.screenBounds(window)) }
    }

    /** The rows a View list shows now; a tap on one is the list's item click, as a screen reader's. */
    private fun rows(list: ListView): List<Row> = (0 until list.childCount).map { at ->
        val row = list.getChildAt(at)
        val position = list.firstVisiblePosition + at
        Row(UiNodes.texts(row).map { it.value }, UiNodes.screenBounds(row)) {
            list.performItemClick(row, position, list.getItemIdAtPosition(position))
        }
    }

    /**
     * The rows of a list drawn by Compose in the pop-up [window]: each node in it that can be chosen, where all of it
     * is (a row partly scrolled out of the list too), as a View row's bounds are.
     */
    private fun composeRows(window: View): List<Row> = mutableListOf<Row>().also { rows ->
        UiNodes.walk(window, { owner, node ->
            val choose = node.config.getOrNull(SemanticsActions.OnClick)?.action ?: return@walk
            val texts = node.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty()
            val whole = ComposeRect(node.positionInRoot, node.size.toSize())
            rows += Row(texts, UiNodes.onScreen(owner, whole), choose)
        }, merging = true) { }
    }

    private fun views(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    /** The top views of pop-up windows: Compose's own (Popup, DropdownMenu), and the platform's (PopupWindow). */
    private val POP_UPS = setOf("androidx.compose.ui.window.PopupLayout", "android.widget.PopupWindow\$PopupDecorView")
}
