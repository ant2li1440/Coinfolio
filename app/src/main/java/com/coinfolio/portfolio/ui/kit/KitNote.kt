package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A note of a page drawn as one Compose view (ViewKit.notePart), as a TextView drew it: [value] at [size] sp in
 * [color], 5dp above and below ([KitSpaced]). The colour comes as the note shows it: ViewKit mutes a gain or loss
 * colour while the amounts are hidden.
 */
object KitNote {
    @JvmStatic
    fun part(value: String?, size: Int, color: Int): PagePart = object : PagePart {
        @Composable
        override fun Content() = KitSpaced(value.orEmpty(), size.sp, color)
    }
}

private const val ENDS_DP = 5

/** A note of a dialog or form: [value] at [size] in [color] (KitFormText), 5dp above and below. */
@Composable
internal fun KitFormNote(value: String, size: Int, color: Int) =
    KitFormText(value, size, color, bold = false, Modifier.padding(vertical = ENDS_DP.dp))
