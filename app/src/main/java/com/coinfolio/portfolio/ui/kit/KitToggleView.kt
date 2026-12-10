package com.coinfolio.portfolio.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.AbstractComposeView
import java.util.function.Consumer

/**
 * A control of a dialog's form that is on or off, drawn by Compose (a switch, a check box): [label] in [ink], off at
 * first. [setChecked] turns it over as a tap does, and [setOnCheckedChange] hears each change, as a CompoundButton's
 * listener heard it; [recolor] gives its text the colour of a new theme. Only made from code, so it needs no layout
 * constructors.
 */
@SuppressLint("ViewConstructor")
abstract class KitToggleView(context: Context, protected val label: String, ink: Int) : AbstractComposeView(context) {
    private var on by mutableStateOf(false)
    private var tone by mutableIntStateOf(ink)
    private var listener: Consumer<Boolean>? = null

    /** Whether it is on. A change comes from outside Compose: it is written in a snapshot of its own. */
    var isChecked: Boolean
        get() = on
        set(value) {
            if (value == on) return
            Snapshot.withMutableSnapshot { on = value }
            listener?.accept(value)
        }

    /** The colour of its text. */
    protected val ink: Int get() = tone

    fun setOnCheckedChange(change: Consumer<Boolean>) {
        listener = change
    }

    /** The dialog was restyled for a new theme: the text takes its [ink]. */
    fun recolor(ink: Int) {
        Snapshot.withMutableSnapshot { tone = ink }
    }
}
