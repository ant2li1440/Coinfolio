package com.coinfolio.portfolio.ui.portfolio

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.KitField
import com.coinfolio.portfolio.ui.kit.KitFieldLook
import com.coinfolio.portfolio.ui.kit.KitFieldState
import com.coinfolio.portfolio.ui.kit.KitFieldWords
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitType
import com.coinfolio.portfolio.ui.kit.kitViewSize

/** The search's look on the home page: the label's colour ([muted]) and the [field]'s. */
class HomeSearchLook(val muted: Int, val field: KitFieldLook)

/**
 * The search under «Активы» on the home page, drawn by Compose as one view: the label «Найти в портфеле» and, 3dp
 * under it, the field for a coin's name or ticker. What is typed and the cursor live in the [KitFieldState] the page
 * keeps, so a redraw of the page shows them as they were.
 */
object HomeSearch {
    @JvmStatic
    fun view(context: Context, look: HomeSearchLook, state: KitFieldState): View =
        ComposeView(context).apply { setContent { Search(look, state) } }
}

private const val LABEL = "Найти в портфеле"
private const val LABEL_SP = 13
private const val LABEL_ENDS_DP = 5
private const val GAP_DP = 3
private val WORDS = KitFieldWords("Название или тикер", "Поиск по названию или тикеру актива")

/**
 * As ViewKit.input laid them: the label as ViewKit.addText (13sp sized as a TextView sizes it, 5dp above and below),
 * then the field.
 */
@Composable
private fun Search(look: HomeSearchLook, state: KitFieldState) {
    Column(Modifier.fillMaxWidth()) {
        val label = kitType(LABEL_SP.sp).copy(fontSize = kitViewSize(LABEL_SP))
        KitLabel(LABEL, label, look.muted, Modifier.padding(vertical = LABEL_ENDS_DP.dp))
        Spacer(Modifier.height(kitPixels(GAP_DP)))
        KitField(state, WORDS, look.field)
    }
}
