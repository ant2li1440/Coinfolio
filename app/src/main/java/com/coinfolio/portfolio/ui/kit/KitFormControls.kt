package com.coinfolio.portfolio.ui.kit

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.function.BooleanSupplier
import java.util.function.Consumer

/*
 * The controls of a form drawn as one Compose view ([FormColumnView]) that are turned or moved rather than typed in
 * or tapped once: what were the KitToggleViews of a dialog's column.
 */

/**
 * A switch of a form saying [label], [on] or off: a tap turns it over and tells [change] its new state, as the listener
 * of KitSwitchView heard it.
 */
class FormSwitch(val label: String, on: Boolean, private val change: Consumer<Boolean>) {
    var on by mutableStateOf(on)
        private set

    /** Turns it [to] on or off, as a tap does: [change] hears of it. */
    internal fun turn(to: Boolean) {
        on = to
        change.accept(to)
    }
}

/** The controls of a form, each drawn as the View it replaces was in the form's column. */
object KitFormControls {
    /**
     * The [switch] ([KitSwitch], as KitSwitchView drew it) in the form's ink, at least 48dp high, no margins; a tap
     * turns it over.
     */
    @JvmStatic
    fun toggle(switch: FormSwitch): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) =
            KitSwitch(switch.label, switch.on, look.ink, { switch.turn(it) })
    }
}
