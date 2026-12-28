package com.coinfolio.portfolio

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.spaced

/** Vogue typography for Compose screens. */
object VogueType {
    val display = FontFamily(Font(R.font.cormorant_medium, FontWeight.Medium),
        Font(R.font.cormorant_semibold, FontWeight.SemiBold))
    val body = FontFamily(Font(R.font.manrope_regular, FontWeight.Normal),
        Font(R.font.manrope_medium, FontWeight.Medium),
        Font(R.font.manrope_semibold, FontWeight.SemiBold), Font(R.font.manrope_bold, FontWeight.Bold))

    fun figure(size: TextUnit, weight: FontWeight = FontWeight.Medium) =
        TextStyle(fontFamily = display, fontWeight = weight, fontSize = size, fontFeatureSettings = "lnum")
    fun text(size: TextUnit, weight: FontWeight = FontWeight.Normal) =
        TextStyle(fontFamily = body, fontWeight = weight, fontSize = size, fontFeatureSettings = "tnum")
    fun overline() =
        TextStyle(fontFamily = body, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, letterSpacing = spaced(1.6.sp))
}
