package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** From this size of its text a row's sign is larger (ViewKit.assetRow). */
private const val LARGE_TEXT_SP = 22
private const val SIGN_DP = 36
private const val LARGE_SIGN_DP = 44

/** The text starts this far after the sign. */
private const val GAP_DP = 12

/**
 * A row that names a coin, as ViewKit.assetRow lays it out in Views: the coin's [sign] (KitCoinSign, 36dp across, or
 * 44dp for a text from 22sp), and [title] at [size] sp, semi-bold, in [ink] (as KitFormText), 12dp after the sign,
 * each centred in the row's height. The title has all the room left, as the TextView had: the overhang of its last
 * letter is drawn, not cut at the end of the text. [padding] goes round it: 6dp above and below in a form; 12dp at the
 * sides as well in an open list of coins.
 */
@Composable
fun KitAssetRow(
    sign: KitCoinSignLook,
    title: String,
    size: Int,
    ink: Int,
    padding: PaddingValues,
) {
    Row(Modifier.padding(padding), verticalAlignment = KitCenterVertically) {
        KitCoinSign(sign, if (size >= LARGE_TEXT_SP) LARGE_SIGN_DP else SIGN_DP)
        Box(Modifier.weight(1f).padding(start = GAP_DP.dp)) { KitLabel(title, kitFormType(size, bold = true), ink) }
    }
}
