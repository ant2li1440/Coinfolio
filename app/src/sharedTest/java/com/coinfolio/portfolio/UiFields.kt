package com.coinfolio.portfolio

import android.graphics.Rect
import android.text.method.PasswordTransformationMethod
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString

/**
 * The text fields of a window as a screen reader finds them, as UiNodes finds its controls, whether a field is an
 * EditText or drawn by Compose: what is typed in it, its hint, what it is called, whether what is typed is hidden,
 * whether it has the cursor and where.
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
     * what a screen reader calls it, whether what is typed is [hidden] (shown as dots, as a password; a hidden field
     * drawn by Compose tells only as many dots as is typed in it), where the cursor is in it (null when the field does
     * not have the cursor), and where the field is on screen.
     */
    @Suppress("LongParameterList") // each is a thing a screen reader tells of the field, read on its own
    class Field(
        val text: String,
        val hint: String,
        val description: String,
        val hidden: Boolean,
        val cursor: Int?,
        val bounds: Rect,
        private val hands: Hands,
    ) {
        /** Whether the field has the cursor. */
        val focused: Boolean get() = cursor != null

        /**
         * Puts [value] in the field in place of what was there, the cursor after it, as typing it would: what the
         * field does not take (a number field takes no letters) is left out.
         */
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
        val hidden = SemanticsProperties.Password in config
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
        return Field(typed, hint, description, hidden, cursor, UiNodes.onScreen(owner, node.boundsInRoot), hands)
    }

    /**
     * The keyboard that the text field with the cursor under [root] asks for, as the system's keyboard reads it
     * (EditorInfo.inputType: the kind of text, and whether it starts sentences with a capital); null when no text field
     * there has the cursor.
     */
    @JvmStatic fun keyboard(root: View): Int? {
        val focused = root.findFocus()?.takeIf { it.onCheckIsTextEditor() } ?: return null
        val info = EditorInfo()
        return if (focused.onCreateInputConnection(info) == null) null else info.inputType
    }

    /**
     * Presses a key of the system's keyboard that types [key] at the cursor of the text field with the cursor under
     * [root], as the keyboard sends it (commitText); false when no text field there has the cursor or takes the
     * keyboard. What the field kept of it shows in what is typed.
     */
    @JvmStatic fun press(root: View, key: String): Boolean {
        val focused = root.findFocus()?.takeIf { it.onCheckIsTextEditor() }
        return focused?.onCreateInputConnection(EditorInfo())?.commitText(key, 1) == true
    }

    /** How a keyboard deletes what is before the cursor. */
    enum class Deleting {
        /** The system's keyboard asks the field to delete the character before the cursor (deleteSurroundingText). */
        TEXT,

        /** The system's keyboard sends its delete key to the field (sendKeyEvent), as some do in an empty place. */
        KEY,

        /** A keyboard plugged into the phone: its delete key goes to the window. */
        HARD_KEY,
    }

    /**
     * Presses delete once (a key is pressed and let go) in the text field with the cursor under [root], the way [how]
     * says, as the keyboard would; false when no text field there has the cursor or takes the keyboard. What it
     * deleted shows in what is typed: what the field answers says nothing (a key it passes on to the window is
     * answered false).
     */
    @JvmStatic fun delete(root: View, how: Deleting): Boolean {
        val focused = root.findFocus()?.takeIf { it.onCheckIsTextEditor() } ?: return false
        val keys = listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).map { KeyEvent(it, KeyEvent.KEYCODE_DEL) }
        val connection = if (how == Deleting.HARD_KEY) null else focused.onCreateInputConnection(EditorInfo())
        when (how) {
            Deleting.HARD_KEY -> keys.forEach { root.dispatchKeyEvent(it) }
            Deleting.TEXT -> connection?.deleteSurroundingText(1, 0)
            Deleting.KEY -> keys.forEach { connection?.sendKeyEvent(it) }
        }
        return how == Deleting.HARD_KEY || connection != null
    }

    private fun field(view: EditText): Field {
        val hands = object : Hands {
            override fun type(value: String) {
                // Through the field's filters, as typing goes (setText would put in what the field does not take).
                view.text.replace(0, view.text.length, value)
                view.setSelection(view.text.length)
            }

            override fun place(at: Int) = view.setSelection(at)
        }
        val hint = if (view.text.isEmpty()) view.hint?.toString().orEmpty() else ""
        val description = view.contentDescription?.toString().orEmpty()
        val hidden = view.transformationMethod is PasswordTransformationMethod
        val cursor = if (view.hasFocus()) view.selectionStart else null
        return Field(view.text.toString(), hint, description, hidden, cursor, UiNodes.screenBounds(view), hands)
    }
}
