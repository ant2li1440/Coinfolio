package com.coinfolio.portfolio.ui.kit

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp

/** How much of the sign's side rounds each of its corners, as a phone rounds the icon of an app. */
private const val CORNER_PART = 0.24f

/** The letter of a sign without a logo is this part of the sign's side high (sp for dp). */
private const val LETTER_PART = 0.5f

/**
 * Whose sign it is, an exchange's or a wallet's: its [name] and its [logo], a picture the app carries; none for one
 * the app has no picture of, whose sign is the first letter of its name.
 */
class KitBrand(val name: String, @DrawableRes val logo: Int?) {
    /** What stands for the brand without a logo: the first letter of its name, as a capital. */
    val letter: String = name.trim().take(1).uppercase()
}

/**
 * [brand]'s sign, [size] dp across: its logo on a square with round corners and an edge in [line] (without one a white
 * logo is lost on a light page and a black one on a dark page); without a logo the brand's letter in [ink] inside the
 * same edge. A screen reader passes over the sign: the name stands beside it.
 */
@Composable
fun KitBrandSign(brand: KitBrand, size: Int, line: Int, ink: Int, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape((size * CORNER_PART).dp)
    Box(
        modifier.size(size.dp).clip(shape).border(kitPixels(1), Color(line), shape),
        contentAlignment = Alignment.Center,
    ) {
        val logo = brand.logo
        if (logo != null) {
            Image(painterResource(logo), null, Modifier.fillMaxSize())
        } else {
            val type = kitType(kitViewSize((size * LETTER_PART).toInt()), bold = true)
            Text(brand.letter, Modifier.clearAndSetSemantics { }, Color(ink), style = type)
        }
    }
}
