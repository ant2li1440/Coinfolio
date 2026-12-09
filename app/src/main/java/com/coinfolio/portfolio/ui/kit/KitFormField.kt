package com.coinfolio.portfolio.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A form field's look: its label's colour ([muted]) and the [field]'s own. */
class KitFormFieldLook(val muted: Int, val field: KitFieldLook)

private const val LABEL_SP = 13
private const val LABEL_ENDS_DP = 5
private const val GAP_DP = 3

/**
 * A field of a form with its [label] above it, as the forms laid out their EditTexts: the label as ViewKit.addFormNote
 * (13sp sized as a TextView sizes it, 5dp above and below, translated), 3dp under it the field ([KitField]). Without a
 * label (null: the form puts its own above, apart) it is the field alone. Its width is what it is given; where it is
 * only given room (a dialog finding how wide to be), it takes what its label and field need, as the EditText did, not
 * all the room.
 */
@Composable
fun KitFormField(
    label: String?,
    state: KitFieldState,
    words: KitFieldWords,
    look: KitFormFieldLook,
    keyboard: KitKeyboard = KitKeyboard.TEXT,
) {
    Column(Modifier.width(IntrinsicSize.Max)) {
        if (label != null) {
            val type = kitType(LABEL_SP.sp).copy(fontSize = kitViewSize(LABEL_SP))
            KitLabel(label, type, look.muted, Modifier.padding(vertical = LABEL_ENDS_DP.dp))
            Spacer(Modifier.height(kitPixels(GAP_DP)))
        }
        KitField(state, words, look.field, keyboard = keyboard)
    }
}

/**
 * A form field ([KitFormField]) for pages and dialogs built from Views (ViewKit.field). What is typed and the cursor
 * live in [state], kept by the page or the form. A dialog's field takes a new look when the dialog is restyled
 * (AccountDialogs): the theme changed while it was on screen; and new words when the form says so ([reword]). Only
 * made from code, so it needs no layout constructors.
 */
@SuppressLint("ViewConstructor")
class KitFormFieldView(
    context: Context,
    private val label: String?,
    private val state: KitFieldState,
    words: KitFieldWords,
    look: KitFormFieldLook,
    private val keyboard: KitKeyboard,
) : AbstractComposeView(context) {
    private var words by mutableStateOf(words)
    private var look by mutableStateOf(look)

    /**
     * Says [words] from now on: its hint while it is empty, and what a screen reader calls it (as EditText.setHint).
     */
    fun reword(words: KitFieldWords) {
        this.words = words
    }

    /** How the field sits in its place ([KitFieldFit]): a restyled field keeps it. */
    val fit: KitFieldFit get() = look.field.fit

    /** Draws the field in [look] from now on. */
    fun restyle(look: KitFormFieldLook) {
        this.look = look
    }

    /**
     * Says that a text is typed here. A dialog lets the keyboard open only when its view holds a text editor as it
     * is made (AlertController.canTextInput); the field drawn by Compose is no such view until it has the cursor.
     */
    override fun onCheckIsTextEditor(): Boolean = true

    @Composable
    override fun Content() {
        KitFormField(label, state, words, look, keyboard)
    }
}
