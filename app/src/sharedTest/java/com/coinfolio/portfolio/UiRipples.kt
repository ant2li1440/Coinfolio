package com.coinfolio.portfolio

import android.graphics.drawable.RippleDrawable
import android.view.View

/** The ripples of a window as the platform holds them: Robolectric and device tests alike. */
object UiRipples {
    /**
     * How many ripples under [root] are held pressed: a View's own background, or the one Compose draws for a pressed
     * node (a View it adds to its root while the finger is down). Where nothing draws a ripple, as in Robolectric,
     * this is how a press shows it is there.
     */
    @JvmStatic fun pressed(root: View): Int {
        var pressed = 0
        UiNodes.walk(root, { _, _ -> }) { view ->
            val ripple = view.background as? RippleDrawable
            if (ripple != null && android.R.attr.state_pressed in ripple.state) pressed++
        }
        return pressed
    }
}
