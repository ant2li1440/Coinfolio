package com.coinfolio.portfolio.ui.kit

import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * Drawables of the theme that Compose draws as a View draws its own (a switch's track and thumb, a radio button, a
 * check box): [show] gives them a state, at once the first time, as a new View shows them, and after that as they run
 * the change themselves, frame by frame. Each frame counts in [tick]: what draws them reads it, so it is drawn again
 * for each frame.
 */
internal class KitThemeDrawables(private vararg val drawables: Drawable) : Drawable.Callback {
    var tick by mutableIntStateOf(0)
        private set
    private val frames = Handler(Looper.getMainLooper())
    private var shown: IntArray? = null

    init {
        drawables.forEach { it.callback = this }
    }

    /** The drawables in [state]: at once the first time; after that, as each runs the change. */
    fun show(state: IntArray) {
        if (shown?.contentEquals(state) == true) return
        val first = shown == null
        shown = state
        for (drawable in drawables) {
            drawable.state = state
            if (first) drawable.jumpToCurrentState()
        }
    }

    /** What draws them has left the screen: their frames stop. */
    fun release() {
        drawables.forEach { it.callback = null }
        frames.removeCallbacksAndMessages(null)
    }

    override fun invalidateDrawable(who: Drawable) {
        tick++
    }

    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) {
        frames.postAtTime(what, who, `when`)
    }

    override fun unscheduleDrawable(who: Drawable, what: Runnable) {
        frames.removeCallbacks(what, who)
    }

    companion object {
        /** The states of a control the user can use, checked or not, in a window that has the focus. */
        val UNCHECKED = intArrayOf(android.R.attr.state_window_focused, android.R.attr.state_enabled)
        val CHECKED = UNCHECKED + android.R.attr.state_checked

        /** The state of a control the user can use, [checked] or not. */
        fun state(checked: Boolean) = if (checked) CHECKED else UNCHECKED

        /** The drawable [attribute] of the theme's style [style] (as radioButtonStyle's button), a copy of its own. */
        @JvmStatic
        fun of(theme: Resources.Theme, style: Int, attribute: Int): Drawable {
            val styled = theme.obtainStyledAttributes(null, intArrayOf(attribute), style, 0)
            val drawable = requireNotNull(styled.getDrawable(0)).mutate()
            styled.recycle()
            return drawable
        }
    }
}
