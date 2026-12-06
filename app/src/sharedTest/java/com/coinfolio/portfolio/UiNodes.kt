package com.coinfolio.portfolio

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import kotlin.math.roundToInt

/**
 * The tappable controls of a window as a screen reader finds them, whether a control is a View or
 * a Compose node: its description, whether it is selected, where it is on screen, and its tap.
 * Robolectric and device tests use it on the main thread, so a screen can move to Compose without
 * rewriting them.
 */
object UiNodes {
    class Node(val description: String, val selected: Boolean, val bounds: Rect, private val tap: () -> Boolean) {
        /** Taps the control as its click handler would be called; true when it was handled. */
        fun click(): Boolean = tap()
    }

    /** Every visible tappable control with a description under [root], in drawing order. */
    @JvmStatic fun all(root: View): List<Node> = mutableListOf<Node>().also { collect(root, it) }

    /** The control described exactly as [description], or null. */
    @JvmStatic fun find(root: View, description: String): Node? =
        all(root).firstOrNull { it.description == description }

    private fun collect(view: View, out: MutableList<Node>) {
        if (view.visibility != View.VISIBLE) return
        if (view is ViewRootForTest) {
            composeNodes(view, out)
            return
        }
        val description = view.contentDescription?.toString()
        if (view.isClickable && !description.isNullOrEmpty()) {
            out += Node(description, view.isSelected, screenBounds(view)) { view.performClick() }
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) collect(view.getChildAt(i), out)
    }

    private fun composeNodes(root: ViewRootForTest, out: MutableList<Node>) {
        val origin = IntArray(2).also { root.view.getLocationOnScreen(it) }
        for (node in root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)) {
            val click = node.config.getOrNull(SemanticsActions.OnClick)?.action
            val description = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")
            if (click == null || description.isNullOrEmpty()) continue
            val box = node.boundsInRoot
            val bounds = Rect(
                origin[0] + box.left.roundToInt(), origin[1] + box.top.roundToInt(),
                origin[0] + box.right.roundToInt(), origin[1] + box.bottom.roundToInt(),
            )
            out += Node(description, node.config.getOrNull(SemanticsProperties.Selected) == true, bounds, click)
        }
    }

    private fun screenBounds(view: View): Rect {
        val at = IntArray(2).also { view.getLocationOnScreen(it) }
        return Rect(at[0], at[1], at[0] + view.width, at[1] + view.height)
    }
}
