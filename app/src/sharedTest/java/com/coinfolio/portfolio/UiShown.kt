package com.coinfolio.portfolio

import androidx.compose.ui.semantics.SemanticsNode

/**
 * Whether this node is on screen, as a screen reader finds it: no layout around it was measured and then left
 * unplaced. A lazy list keeps rows it scrolled away composed, measured, unplaced; Compose does not tell a screen
 * reader of them. A node not laid out yet (nothing measured it) is taken as shown: the coming layout places it.
 */
internal fun SemanticsNode.isShown(): Boolean =
    generateSequence(layoutInfo) { it.parentInfo }.none { !it.isPlaced && (it.width > 0 || it.height > 0) }
