package com.coinfolio.portfolio

import android.graphics.Rect
import android.view.View
import android.widget.EditText
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString

/**
 * The text fields of a window as a screen reader finds them, as UiNodes finds its controls, whether a field is an
 * EditText or drawn by Compose: what is typed in it, its hint, what it is called, whether it has the cursor and where.
 * Robolectric and device tests use it on the main thread, so a field can move to Compose without rewriting them.
 */
object UiFields {
    /**
     * What a test does in a field as a person would: type in it, or put the cursor at a place in what is typed. Each
     * is one step, and the field is drawn again after it: a Compose field puts the cursor only in the text it drew.
     */
    interface Hands {
        fun type(value: String)
        fun place(at: Int)
    }

    /**
     * A text field: what is typed in it, its [hint] (what it shows while it is empty; empty once something is typed),
     * what a screen reader calls it, where the cursor is in it (null when the field does not have the cursor), and
     * where the field is on screen.
     */
    class Field(
        val text: String,
        val hint: String,
        val description: String,
        val cursor: Int?,
        val bounds: Rect,
        private val hands: Hands,
    ) {
        /** Whether the field has the cursor. */
        val focused: Boolean get() = cursor != null

        /** Puts [value] in the field in place of what was there, the cursor after it, as typing it would. */
        fun type(value: String) = hands.type(value)

        /** Puts the cursor [at] that place in what is typed (once it is drawn), as a tap there would. */
        fun place(at: Int) = hands.place(at)
    }

    /** Every visible text field under [root], an EditText or a Compose field alike, in drawing order. */
    @JvmStatic fun all(root: View): List<Field> = mutableListOf<Field>().also { out ->
        UiNodes.walk(root, { owner, node -> composed(owner, node)?.let { out += it } }) { view ->
            if (view is EditText) out += field(view)
        }
    }

    /**
     * The Compose field [node] is, or null when it is not one: what a screen reader reads of it, its hint being the
     * text it shows while it is empty. Its hands are its own actions, for typing and for the cursor's place.
     */
    private fun composed(owner: ViewRootForTest, node: SemanticsNode): Field? {
        val config = node.config
        val typed = config.getOrNull(SemanticsProperties.EditableText)?.text ?: return null
        val shown = node.children.firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.Text) }
        val hint = if (typed.isEmpty()) shown?.joinToString(" ").orEmpty() else ""
        val description = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
        val focused = config.getOrNull(SemanticsProperties.Focused) == true
        val cursor = if (focused) config.getOrNull(SemanticsProperties.TextSelectionRange)?.start else null
        val hands = object : Hands {
            override fun type(value: String) {
                config[SemanticsActions.SetText].action?.invoke(AnnotatedString(value))
            }

            override fun place(at: Int) {
                config[SemanticsActions.SetSelection].action?.invoke(at, at, false)
            }
        }
        return Field(typed, hint, description, cursor, UiNodes.onScreen(owner, node.boundsInRoot), hands)
    }

    private fun field(view: EditText): Field {
        val hands = object : Hands {
            override fun type(value: String) {
                view.setText(value)
                view.setSelection(value.length)
            }

            override fun place(at: Int) = view.setSelection(at)
        }
        val hint = if (view.text.isEmpty()) view.hint?.toString().orEmpty() else ""
        val description = view.contentDescription?.toString().orEmpty()
        val cursor = if (view.hasFocus()) view.selectionStart else null
        return Field(view.text.toString(), hint, description, cursor, UiNodes.screenBounds(view), hands)
    }
}
