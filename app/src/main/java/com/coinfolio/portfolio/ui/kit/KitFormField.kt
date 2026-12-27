package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val LABEL_SP = 13
private const val LABEL_ENDS_DP = 5
private const val GAP_DP = 3

/**
 * A field of a form with its [label] above it, as the forms laid out their EditTexts: the label as a note of a form
 * (13sp sized as a TextView sizes it, 5dp above and below), 3dp under it the field ([KitField]). Without a
 * label (null: the form puts its own above, apart) it is the field alone. Its width is what it is given; where it is
 * only given room (a dialog finding how wide to be), it takes what its label and field need, as the EditText did, not
 * all the room. What stands [beside] the field, if anything, is on its right.
 */
@Suppress("LongParameterList") // what a field is, and what stands beside it
@Composable
fun KitFormField(
    label: String?,
    state: KitFieldState,
    words: KitFieldWords,
    look: KitFormFieldLook,
    keyboard: KitKeyboard = KitKeyboard.TEXT,
    beside: (@Composable () -> Unit)? = null,
) {
    Column(Modifier.width(IntrinsicSize.Max)) {
        if (label != null) {
            val type = kitType(LABEL_SP.sp).copy(fontSize = kitViewSize(LABEL_SP))
            KitLabel(label, type, look.muted, Modifier.padding(vertical = LABEL_ENDS_DP.dp))
            Spacer(Modifier.height(kitPixels(GAP_DP)))
        }
        if (beside == null) {
            KitField(state, words, look.field, keyboard = keyboard)
        } else {
            Row(verticalAlignment = KitCenterVertically) {
                KitField(state, words, look.field, Modifier.weight(1f), keyboard)
                beside()
            }
        }
    }
}
