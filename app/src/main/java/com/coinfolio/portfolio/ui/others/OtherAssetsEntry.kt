package com.coinfolio.portfolio.ui.others

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitIcon
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.kitType

/**
 * What the row «Другие активы» on the home page shows, worked out by OtherAssetsScreen: [detail] under its title
 * (how many assets, or what they can be) and [amount] in [tone] (their total, or the offer to add one).
 */
class OtherEntryLook(val detail: String, val amount: String, val tone: Int, val ink: Int, val muted: Int)

/** The text and arrow of the home row «Другие активы», drawn by Compose; its frame, press and tap stay Views. */
object OtherAssetsEntry {
    @JvmStatic
    fun view(context: Context, look: OtherEntryLook): View =
        ComposeView(context).apply { setContent { EntryText(look) } }
}

/** ViewKit's place for the arrow (a glyph): the icon is drawn in its middle. */
private const val ARROW_WIDTH_DP = 20
private const val ARROW_HEIGHT_DP = 28

/**
 * As the row's Views were, centred on each other: the title over the detail, taking what the amount (as wide as
 * its text, as a wrap_content TextView) and the arrow leave.
 */
@Composable
private fun EntryText(look: OtherEntryLook) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
        Column(Modifier.weight(1f)) {
            KitLabel("Другие активы", kitType(15.sp, bold = true), look.ink)
            KitLabel(look.detail, kitType(12.sp), look.muted)
        }
        KitLabel(look.amount, kitType(15.sp, bold = true), look.tone, Modifier.width(IntrinsicSize.Max))
        KitIcon("chevron", look.ink, Modifier.size(ARROW_WIDTH_DP.dp, ARROW_HEIGHT_DP.dp))
    }
}
