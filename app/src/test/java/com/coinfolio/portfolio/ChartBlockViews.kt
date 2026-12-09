package com.coinfolio.portfolio

import android.content.Context
import android.view.View
import androidx.compose.ui.platform.ComposeView

/** [block] drawn alone in a view, as the history panel (HistoryPanel) draws it under its controls. */
internal fun blockView(context: Context, block: ChartBlock): View =
    ComposeView(context).apply { setContent { block.Content() } }
