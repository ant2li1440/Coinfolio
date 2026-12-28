package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/**
 * A check box saying [label] in [ink], checked when [checked], as the platform's CheckBox drew it in the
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

/**
 * A row of [content] after the theme's check box, centred in its height and checked when [checked]. A tap anywhere on
 * the row tells [change] the other state; a screen reader hears it as a check box of what is [said].
 */
@Composable
fun KitChecked(checked: Boolean, said: String, change: (Boolean) -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val mark = remember(context) {
        KitThemeDrawables.of(context.theme, android.R.attr.checkboxStyle, android.R.attr.button)
    }
    val drawn = remember(mark) { KitThemeDrawables(mark) }
    DisposableEffect(drawn) { onDispose(drawn::release) }
    SideEffect { drawn.show(KitThemeDrawables.state(checked)) }
    val interactions = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth()
            .toggleable(checked, interactions, null, role = Role.Checkbox, onValueChange = change)
            .semantics { contentDescription = said },
        verticalAlignment = KitCenterVertically,
    ) {
        val side = with(LocalDensity.current) { maxOf(mark.intrinsicWidth, mark.intrinsicHeight, 0).toDp() }
        Spacer(
            Modifier.size(side).indication(interactions, ripple(bounded = false)).drawBehind {
                // Read here, so each frame of the mark's change draws the box again.
                drawn.tick
                mark.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                drawIntoCanvas { mark.draw(it.nativeCanvas) }
            },
        )
        content()
    }
}
