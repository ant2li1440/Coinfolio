package com.coinfolio.portfolio

import android.widget.LinearLayout
import androidx.compose.ui.platform.ComposeView
import com.coinfolio.portfolio.ui.kit.PagePart

/**
 * Adds [part] (when there is one) at the end of this column in a Compose view of its own, as the page under its
 * heading was added when the page was a column of Views: for the tests of that part alone.
 */
internal fun LinearLayout.addPart(part: PagePart?) {
    part ?: return
    addView(ComposeView(context).apply { setContent { part.Content() } })
}
