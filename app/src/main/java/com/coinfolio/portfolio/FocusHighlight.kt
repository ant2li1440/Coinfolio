package com.coinfolio.portfolio

import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireView
import androidx.compose.ui.platform.InspectorInfo
import kotlin.math.roundToInt

/**
 * Android's focus highlight over the content, as a View without a background of its own gets it: the theme's
 * selectableItemBackground, focused, drawn while what follows this modifier has the keyboard's focus out of touch
 * mode. It fades in as the drawable does, from the first frame drawn focused; in touch mode, where such a View has
 * lost its focus, it is not drawn.
 */
internal fun Modifier.focusHighlight(): Modifier = this then FocusHighlightElement

private object FocusHighlightElement : ModifierNodeElement<FocusHighlightNode>() {
    override fun create() = FocusHighlightNode()

    override fun update(node: FocusHighlightNode) = Unit

    override fun InspectorInfo.inspectableProperties() {
        name = "focusHighlight"
    }

    override fun hashCode(): Int = javaClass.hashCode()

    override fun equals(other: Any?): Boolean = other === this
}

/**
 * Hears the focus and the window's touch mode as they change, not a frame later: the drawable's fade starts on the
 * first frame drawn focused, as a View's does.
 */
private class FocusHighlightNode :
    Modifier.Node(),
    DrawModifierNode,
    FocusEventModifierNode,
    Drawable.Callback,
    ViewTreeObserver.OnTouchModeChangeListener {
    private var view: View? = null
    private var drawable: Drawable? = null
    private var focused = false

    private val shown get() = focused && view?.isInTouchMode == false

    override fun onAttach() {
        // The view Compose draws in, and its theme, stay the same while the node is attached.
        val host = requireView()
        view = host
        val attributes = host.context.obtainStyledAttributes(SELECTABLE)
        drawable = attributes.getDrawable(0)?.also { it.callback = this }
        attributes.recycle()
        host.viewTreeObserver.addOnTouchModeChangeListener(this)
        refresh()
    }

    override fun onDetach() {
        view?.viewTreeObserver?.removeOnTouchModeChangeListener(this)
        drawable?.callback = null
        drawable = null
        view = null
    }

    override fun onFocusEvent(focusState: FocusState) {
        focused = focusState.isFocused
        refresh()
    }

    override fun onTouchModeChanged(isInTouchMode: Boolean) = refresh()

    /** The drawable's state follows, as a View's drawable state follows its focus. */
    private fun refresh() {
        drawable?.state = if (shown) FOCUSED else ENABLED
        if (isAttached) invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val highlight = drawable ?: return
        if (!shown) return
        highlight.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
        drawIntoCanvas { highlight.draw(it.nativeCanvas) }
    }

    override fun invalidateDrawable(who: Drawable) {
        if (isAttached) invalidateDraw()
    }

    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) {
        view?.postDelayed(what, `when` - SystemClock.uptimeMillis())
    }

    override fun unscheduleDrawable(who: Drawable, what: Runnable) {
        view?.removeCallbacks(what)
    }

    private companion object {
        val SELECTABLE = intArrayOf(android.R.attr.selectableItemBackground)
        val ENABLED = intArrayOf(android.R.attr.state_enabled)
        val FOCUSED = intArrayOf(android.R.attr.state_focused, android.R.attr.state_enabled)
    }
}
