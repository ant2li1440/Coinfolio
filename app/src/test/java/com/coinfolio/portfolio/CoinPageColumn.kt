package com.coinfolio.portfolio

import android.app.Activity
import android.graphics.Rect
import android.view.View
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import com.coinfolio.portfolio.ui.kit.PageColumnView
import com.coinfolio.portfolio.ui.kit.PagePart

/**
 * The page of [coin] drawn as the app draws it, one Compose view of its parts from its top, on [background], with
 * [side] pixels at its sides as the screen's column has.
 */
internal fun coinPageView(activity: Activity, page: CoinPage, coin: String, background: Int, side: Int): View {
    val parts = ArrayList<PagePart>()
    page.addTo(parts, coin)
    return PageColumnView(activity, parts, Rect(side, 0, side, 0), ScrollState(0)).apply {
        setBackgroundColor(background)
    }
}

/** The history panel of a coin's page drawn without one: nothing. */
internal object NoHistory : PagePart {
    @Composable
    override fun Content() = Unit
}
