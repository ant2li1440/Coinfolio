package com.coinfolio.portfolio

import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.toSize
import kotlin.math.roundToInt

/**
 * The tappable controls of a window as a screen reader finds them, whether a control is a View or
 * a Compose node: its description (a button without one is said by its text), whether it is
 * selected, whether a screen reader calls it a button, whether it can be used, where it is on
 * screen, the View that holds it, its tap and how it takes the keyboard's focus. Robolectric and device tests
 * use it on the main thread, so a screen can move to Compose without rewriting them.
 */
object UiNodes {
    /** What a screen reader says of a control besides its description. */
    class Traits(val selected: Boolean, val button: Boolean, val enabled: Boolean)

    /** A control; [holder] is the View the page placed: the control itself, or the ComposeView it is drawn in. */
    class Node(
        val description: String,
        traits: Traits,
        val bounds: Rect,
        val holder: View,
        private val tap: () -> Boolean,
        private val takeFocus: () -> Boolean,
    ) {
        val selected = traits.selected
        val button = traits.button
        val enabled = traits.enabled

        /** Taps the control as its click handler would be called; true when it was handled. */
        fun click(): Boolean = tap()

        /** Gives the control the keyboard's focus, as moving to it with the keyboard does; true when it took it. */
        fun focus(): Boolean = takeFocus()
    }

    /**
     * Every visible tappable control with a description (or a button's text) under [root], in drawing order. Where a
     * Compose control is: the part of it a scrolled page shows, or all of it ([whole]), also what is out of sight.
     */
    @JvmStatic @JvmOverloads
    fun all(root: View, whole: Boolean = false): List<Node> = mutableListOf<Node>().also { collect(root, it, whole) }

    /** The control described exactly as [description], or null. */
    @JvmStatic fun find(root: View, description: String): Node? =
        all(root).firstOrNull { it.description == description }

    /** A text on screen: what it says and where it is. */
    class Text(val value: String, val bounds: Rect)

    /**
     * Every visible text under [root], from a TextView or a Compose text alike, in drawing order. Where a Compose text
     * is: as [all] says.
     */
    @JvmStatic @JvmOverloads
    fun texts(root: View, whole: Boolean = false): List<Text> = mutableListOf<Text>().also { out ->
        walk(root, { owner, node ->
            val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ")
            if (!text.isNullOrEmpty()) out += Text(text, onScreen(owner, node.box(whole)))
        }) { view ->
            if (view is TextView && view.text.isNotEmpty()) out += Text(view.text.toString(), screenBounds(view))
        }
    }

    /** Every visible content description under [root], of a View or a Compose node alike, in drawing order. */
    @JvmStatic fun descriptions(root: View): List<String> = mutableListOf<String>().also { out ->
        walk(root, { _, node ->
            val said = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")
            if (!said.isNullOrEmpty()) out += said
        }) { view -> view.contentDescription?.toString()?.takeIf { it.isNotEmpty() }?.let { out += it } }
    }

    /**
     * Where each Compose node tagged [tag] (Modifier.testTag) under [root] is on screen, in drawing order: as [all]
     * says.
     */
    @JvmStatic @JvmOverloads
    fun tagged(root: View, tag: String, whole: Boolean = false): List<Rect> = mutableListOf<Rect>().also { out ->
        walk(root, { owner, node ->
            if (node.config.getOrNull(SemanticsProperties.TestTag) == tag) out += onScreen(owner, node.box(whole))
        }) { }
    }

    /**
     * The visible views under [view], in drawing order: [compose] meets each node of a Compose root a screen reader
     * finds ([isShown]) as it is (not merged into its parent), or as a screen reader hears it, its parts merged into it
     * ([merging]); [plain] every other view.
     */
    internal fun walk(
        view: View,
        compose: (ViewRootForTest, SemanticsNode) -> Unit,
        merging: Boolean = false,
        plain: (View) -> Unit,
    ) {
        if (view.visibility != View.VISIBLE) return
        if (view is ViewRootForTest) {
            for (node in view.laidOutNodes(merging)) {
                if (node.isShown()) compose(view, node)
            }
        } else {
            plain(view)
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i), compose, merging, plain)
    }

    private fun collect(view: View, out: MutableList<Node>, whole: Boolean) {
        if (view.visibility != View.VISIBLE) return
        val button = view.accessibilityClassName == Button::class.java.name
        // A button without a description is said by its text.
        val description = view.contentDescription?.toString()
            ?: if (button) (view as? TextView)?.text?.toString() else null
        if (view is ViewRootForTest) {
            composeNodes(view, out, whole)
        } else if (view.isClickable && !description.isNullOrEmpty()) {
            val tap = { view.performClick() }
            val traits = Traits(view.isSelected, button, view.isEnabled)
            out += Node(description, traits, screenBounds(view), view, tap) { view.requestFocus() }
        }
        // A Compose root also holds the Views it shows (AndroidView), like the purchases page's header.
        if (view is ViewGroup) for (i in 0 until view.childCount) collect(view.getChildAt(i), out, whole)
    }

    private fun composeNodes(root: ViewRootForTest, out: MutableList<Node>, whole: Boolean) {
        val holder = root.view.parent as? View ?: root.view
        for (node in root.laidOutNodes(merging = true)) {
            val click = node.config.getOrNull(SemanticsActions.OnClick)?.action
            // Compose tells a screen reader a Role.Button node is an android.widget.Button.
            val button = node.config.getOrNull(SemanticsProperties.Role) == Role.Button
            val text = if (button) node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") else null
            val description = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ") ?: text
            if (click == null || description.isNullOrEmpty() || !node.isShown()) continue
            val bounds = onScreen(root, node.box(whole))
            val selected = node.config.getOrNull(SemanticsProperties.Selected) == true
            val enabled = SemanticsProperties.Disabled !in node.config
            val focus = { node.config.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke() == true }
            out += Node(description, Traits(selected, button, enabled), bounds, holder, click, focus)
        }
    }

    /** [box], in the pixels of a Compose [root], where it is on screen. */
    internal fun onScreen(root: ViewRootForTest, box: ComposeRect): Rect {
        val origin = IntArray(2).also { root.view.getLocationOnScreen(it) }
        return Rect(
            origin[0] + box.left.roundToInt(), origin[1] + box.top.roundToInt(),
            origin[0] + box.right.roundToInt(), origin[1] + box.bottom.roundToInt(),
        )
    }

    internal fun screenBounds(view: View): Rect {
        val at = IntArray(2).also { view.getLocationOnScreen(it) }
        return Rect(at[0], at[1], at[0] + view.width, at[1] + view.height)
    }
}

/**
 * The nodes of this Compose root as it is laid out now. A Compose view lays out what changed since as it is drawn,
 * and a device draws each frame; a Robolectric test draws nothing, so it is laid out here (on the main thread, where it
 * is laid out) as the next frame would.
 */
@OptIn(ExperimentalComposeUiApi::class)
private fun ViewRootForTest.laidOutNodes(merging: Boolean): List<SemanticsNode> {
    if (Looper.myLooper() == Looper.getMainLooper()) measureAndLayoutForTest()
    return semanticsOwner.getAllSemanticsNodes(mergingEnabled = merging)
}

/** Where [this] node is in its root: the part of it not cut off by what holds it, or all of it ([whole]). */
private fun SemanticsNode.box(whole: Boolean): ComposeRect =
    if (whole) ComposeRect(positionInRoot, size.toSize()) else boundsInRoot
