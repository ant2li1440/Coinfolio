package com.coinfolio.portfolio.ui.kit

import androidx.compose.runtime.Composable

/** A row a list draws itself, in Compose, in place of a View; [key] tells it from the list's other rows. */
interface DrawnRow {
    val key: Any

    @Composable
    fun Content()
}

/** Something moving that can be put at rest at once, as AuroraMotion puts the views it moves at rest. */
fun interface Settles {
    fun settle()
}
