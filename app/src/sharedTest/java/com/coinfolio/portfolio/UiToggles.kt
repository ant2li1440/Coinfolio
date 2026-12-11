package com.coinfolio.portfolio

import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.AbsSeekBar
import android.widget.CompoundButton
import android.widget.RadioButton
import android.widget.Switch
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.toSize

/**
 * The switches, check boxes, choices (radio buttons) and sliders of a window as a screen reader finds them, as UiNodes
 * finds its controls, whether a control is a View or drawn by Compose: what it says, what kind it is, whether it is on
 * (checked, chosen) and its tap; what a slider is called, its value and its range, and how it is moved. Robolectric
 * and device tests use it on the main thread, so a control can move to Compose without rewriting them.
 */
object UiToggles {
    /** What a screen reader calls a control: a switch, a check box, or one choice of several (a radio button). */
    enum class Kind { SWITCH, CHECK_BOX, CHOICE }

    /**
     * A control that is on or off: what it says ([label]), its [kind], whether it is [on] (checked, chosen) and can be
     * used ([enabled]), where it is on screen (all of it, as a View's bounds are, even where a column that scrolls cuts
     * it off) and the View that holds it (the control itself, or the Compose view it is drawn in).
     */
    @Suppress("LongParameterList") // each is a thing a screen reader tells of the control, read on its own
    class Toggle(
        val label: String,
        val kind: Kind,
        val on: Boolean,
        val enabled: Boolean,
        val bounds: Rect,
        val holder: View,
        private val tap: () -> Boolean,
    ) {
        /** Taps the control as a person would; true when it was handled. */
        fun click(): Boolean = tap()
    }

    /**
     * A slider: what a screen reader calls it ([description]), its [value] in its [range], where it is on screen (all
     * of it, as a View's bounds are, even where a column that scrolls cuts it off) and the View that holds it (the
     * slider itself, or the Compose view it is drawn in).
     */
    class Slider(
        val description: String,
        val value: Float,
        val range: ClosedFloatingPointRange<Float>,
        val bounds: Rect,
        val holder: View,
        private val move: (Float) -> Boolean,
    ) {
        /** Moves the slider to [to], as a screen reader setting it there does; true when it was handled. */
        fun set(to: Float): Boolean = move(to)
    }

    /** Every visible switch, check box and choice under [root], in drawing order. */
    @JvmStatic fun all(root: View): List<Toggle> = mutableListOf<Toggle>().also { out ->
        UiNodes.walk(root, { owner, node ->
            val (kind, on) = toggled(node) ?: return@walk
            val label = node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ").orEmpty()
            val enabled = SemanticsProperties.Disabled !in node.config
            val tap = node.config.getOrNull(SemanticsActions.OnClick)?.action ?: { false }
            val holder = owner.view.parent as? View ?: owner.view
            val bounds = UiNodes.onScreen(owner, ComposeRect(node.positionInRoot, node.size.toSize()))
            out += Toggle(label, kind, on, enabled, bounds, holder, tap)
        }, merging = true) { view ->
            if (view is CompoundButton) {
                val kind = when (view) {
                    is Switch -> Kind.SWITCH
                    is RadioButton -> Kind.CHOICE
                    else -> Kind.CHECK_BOX
                }
                val bounds = UiNodes.screenBounds(view)
                val label = view.text.toString()
                // It turns over on a tap whether or not it has a click listener (performClick says only that).
                val tap = {
                    view.performClick()
                    view.isEnabled && view.isClickable
                }
                out += Toggle(label, kind, view.isChecked, view.isEnabled, bounds, view, tap)
            }
        }
    }

    /** The control that says exactly [label]; it fails when there is none or more than one. */
    @JvmStatic fun find(root: View, label: String): Toggle = all(root).single { it.label == label }

    /** Every visible slider under [root], in drawing order. */
    @JvmStatic fun sliders(root: View): List<Slider> = mutableListOf<Slider>().also { out ->
        UiNodes.walk(root, { owner, node ->
            val range = node.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) ?: return@walk
            val set = node.config.getOrNull(SemanticsActions.SetProgress)?.action ?: return@walk
            val said = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
            val bounds = UiNodes.onScreen(owner, ComposeRect(node.positionInRoot, node.size.toSize()))
            val holder = owner.view.parent as? View ?: owner.view
            out += Slider(said, range.current, range.range, bounds, holder) { set(it) }
        }, merging = true) { view ->
            if (view is AbsSeekBar) {
                val range = view.min.toFloat()..view.max.toFloat()
                val said = view.contentDescription?.toString().orEmpty()
                out += Slider(said, view.progress.toFloat(), range, UiNodes.screenBounds(view), view) { to ->
                    // As a screen reader sets it: the seek bar tells its listener the change came from the user.
                    val value = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, to) }
                    view.performAccessibilityAction(SET_PROGRESS, value)
                }
            }
        }
    }

    private val SET_PROGRESS = AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id

    /** The kind of control [node] is and whether it is on, or null when it is not one. */
    private fun toggled(node: SemanticsNode): Pair<Kind, Boolean>? {
        val role = node.config.getOrNull(SemanticsProperties.Role)
        val state = node.config.getOrNull(SemanticsProperties.ToggleableState)
        return when {
            role == Role.RadioButton -> Kind.CHOICE to (node.config.getOrNull(SemanticsProperties.Selected) == true)
            state != null -> (if (role == Role.Switch) Kind.SWITCH else Kind.CHECK_BOX) to (state == ToggleableState.On)
            else -> null
        }
    }
}
