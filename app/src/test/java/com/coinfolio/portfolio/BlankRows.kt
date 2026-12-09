package com.coinfolio.portfolio

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.ui.kit.DrawnRow
import java.util.function.IntFunction

/**
 * Rows a list draws, for tests: blank, [heightDp] tall, each tagged [TAG] so it is found on screen, and known by its
 * place among the rows (its key).
 */
object BlankRows {
    const val TAG = "blank-row"

    @JvmStatic
    fun of(heightDp: Int): IntFunction<DrawnRow> = rows(heightDp, Modifier)

    /** As [of], with rows that can take focus, as a coin row can. */
    @JvmStatic
    fun focusable(heightDp: Int): IntFunction<DrawnRow> = rows(heightDp, Modifier.focusable())

    private fun rows(heightDp: Int, more: Modifier) = IntFunction<DrawnRow> { index ->
        object : DrawnRow {
            override val key: Any = index

            @Composable
            override fun Content() = Box(Modifier.fillMaxWidth().height(heightDp.dp).testTag(TAG).then(more))
        }
    }
}
