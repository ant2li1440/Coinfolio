package com.coinfolio.portfolio.ui.kit

import android.content.Context
import android.view.View
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.sp

/**
 * A note in a column or panel that is still made of Views, drawn by Compose as ViewKit.addText drew it with a
 * TextView: [value] at [size] sp in [color], 5dp above and below ([KitSpaced]). The colour comes as the note shows
 * it: ViewKit mutes a gain or loss colour while the amounts are hidden.
 */
object KitNote {
    @JvmStatic
    fun view(context: Context, value: String?, size: Int, color: Int): View =
        ComposeView(context).apply { setContent { KitSpaced(value.orEmpty(), size.sp, color) } }
}
