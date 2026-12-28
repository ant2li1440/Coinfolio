package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.exchanges.ExchangesColors

/** Whether something is [on], said by [label], and what that means ([note]), if it is told; a tap runs [turn]. */
class NotedSwitch(val label: String, val on: Boolean, val note: String?, val turn: (Boolean) -> Unit)

/** [switch] across the page with its note under it. */
@Composable
fun KitNotedSwitch(switch: NotedSwitch, colors: ExchangesColors) {
    KitSwitch(switch.label, switch.on, colors.ink, switch.turn, Modifier.fillMaxWidth())
    switch.note?.let { KitSpaced(it, 12.sp, colors.muted) }
}
