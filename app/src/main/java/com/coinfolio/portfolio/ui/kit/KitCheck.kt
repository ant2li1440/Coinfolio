package com.coinfolio.portfolio.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role

/**
 * A check box saying [label] (translated) in [ink], checked when [checked], as the platform's CheckBox drew it in the
 * app's theme: the theme's box (checkboxStyle's button) at the start of a row at least [least] dp high, the text after
 * it ([MarkedRow]). A tap anywhere on the row tells [change] the other state; a screen reader hears it as a check box.
 */
@Composable
fun KitCheck(label: String, checked: Boolean, ink: Int, least: Int, change: (Boolean) -> Unit) {
    val context = LocalContext.current
    val mark = remember(context) {
        KitThemeDrawables.of(context.theme, android.R.attr.checkboxStyle, android.R.attr.button)
    }
    val interactions = remember { MutableInteractionSource() }
    val tap = Modifier.toggleable(checked, interactions, null, role = Role.Checkbox, onValueChange = change)
    MarkedRow(label, ink, least, mark, checked, interactions, tap)
}

/** A check box for a dialog's form ([KitCheck]) in a row at least [least] dp high, as [KitToggleView] holds it. */
@SuppressLint("ViewConstructor")
class KitCheckView(context: Context, label: String, ink: Int, private val least: Int) :
    KitToggleView(context, label, ink) {
    @Composable
    override fun Content() = KitCheck(label, isChecked, ink, least, { isChecked = it })
}
