package com.coinfolio.portfolio.ui.portfolio

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import kotlin.math.ceil
import kotlin.math.roundToInt

/*
 * «Coinfolio» drawn from outlines instead of set in a font: the letters of Bodoni Moda Medium (SIL Open Font
 * License 1.1), taken from the font the logo used to be set in, so the app carries no font for its one word in
 * Bodoni. Outlines are in the font's units (2000 to the em), y down from the baseline; the font sets the word
 * without kerning.
 */

private const val WORD = "Coinfolio"
private const val UNITS_PER_EM = 2000f

/** The font's ascent and descent (hhea), which made the text's line: its box is as tall. */
private const val ASCENT = 2250f
private const val DESCENT = 800f

/** How far each letter moves the next one on, in the font's units. */
private const val ADVANCE_C = 1436
private const val ADVANCE_O = 1125
private const val ADVANCE_I = 619
private const val ADVANCE_N = 1209
private const val ADVANCE_F = 804
private const val ADVANCE_L = 683

private class Letter(val advance: Int, outline: String) {
    val path: Path = PathParser().parsePathString(outline).toPath()
}

private val LETTERS = mapOf(
    'C' to Letter(
        ADVANCE_C,
        "M797 20Q588 20 433 -80Q278 -180 192.5 -354Q107 -528 107 -750Q107 -973 192.5 -1146.5" +
        "Q278 -1320 433 -1420Q588 -1520 797 -1520Q895 -1520 982.5 -1486.5Q1070 -1453 1136 -1392" +
        "L1256 -1500H1291V-1081H1251Q1237 -1200 1174.5 -1288Q1112 -1376 1018.5 -1424Q925 -1472 817 -1472" +
        "Q692 -1472 606 -1411.5Q520 -1351 468 -1247.5Q416 -1144 392.5 -1015Q369 -886 369 -750" +
        "Q369 -614 392.5 -485Q416 -356 468 -252.5Q520 -149 606 -88.5Q692 -28 817 -28Q916 -28 995 -58" +
        "Q1074 -88 1132.5 -141.5Q1191 -195 1226 -266Q1261 -337 1271 -419H1311V0H1276L1166 -115" +
        "Q1099 -52 1004.5 -16Q910 20 797 20Z",
    ),
    'o' to Letter(
        ADVANCE_O,
        "M564 20Q420 20 315 -46Q210 -112 153 -221Q96 -330 96 -460Q96 -590 153 -699Q210 -808 315 -873.5" +
        "Q420 -939 564 -939Q707 -939 811.5 -873.5Q916 -808 972.5 -699Q1029 -590 1029 -460" +
        "Q1029 -330 972.5 -221Q916 -112 811.5 -46Q707 20 564 20ZM564 -19Q637 -19 683.5 -58.5" +
        "Q730 -98 755 -163.5Q780 -229 789.5 -307Q799 -385 799 -460Q799 -536 789.5 -613.5" +
        "Q780 -691 755 -756.5Q730 -822 683.5 -861.5Q637 -901 564 -901Q490 -901 443.5 -861.5" +
        "Q397 -822 372 -756.5Q347 -691 337.5 -613.5Q328 -536 328 -460Q328 -385 337.5 -307" +
        "Q347 -229 372 -163.5Q397 -98 443.5 -58.5Q490 -19 564 -19Z",
    ),
    'i' to Letter(
        ADVANCE_I,
        "M312 -1247Q257 -1247 218 -1286.5Q179 -1326 179 -1382Q179 -1438 218 -1477Q257 -1516 312 -1516" +
        "Q369 -1516 408 -1477Q447 -1438 447 -1382Q447 -1326 408 -1286.5Q369 -1247 312 -1247ZM416 -920V-39" +
        "H548V0H76V-39H208V-881H76V-920Z",
    ),
    'n' to Letter(
        ADVANCE_N,
        "M402 -920V-39H524V0H66V-39H199V-881H66V-920ZM1012 -639V-39H1145V0H685V-39H808V-610" +
        "Q808 -694 800.5 -754.5Q793 -815 768.5 -847.5Q744 -880 693 -880Q619 -880 564 -838" +
        "Q509 -796 473.5 -730Q438 -664 420 -589.5Q402 -515 402 -448L376 -444Q376 -512 393 -596.5" +
        "Q410 -681 451 -759Q492 -837 561.5 -888Q631 -939 737 -939Q853 -939 911.5 -900.5Q970 -862 991 -794" +
        "Q1012 -726 1012 -639Z",
    ),
    'f' to Letter(
        ADVANCE_F,
        "M229 0V-1023Q229 -1157 277.5 -1270Q326 -1383 419.5 -1451.5Q513 -1520 648 -1520" +
        "Q731 -1520 787.5 -1488.5Q844 -1457 873 -1409.5Q902 -1362 902 -1314Q902 -1247 863.5 -1212.5" +
        "Q825 -1178 775 -1178Q747 -1178 718.5 -1190Q690 -1202 670.5 -1228.5Q651 -1255 651 -1299" +
        "Q651 -1357 691 -1389Q731 -1421 773 -1421Q804 -1421 833 -1408Q862 -1395 881 -1371" +
        "Q900 -1347 900 -1314H862Q862 -1357 835.5 -1395.5Q809 -1434 761.5 -1457.5Q714 -1481 652 -1481" +
        "Q572 -1481 524 -1433.5Q476 -1386 455 -1296.5Q434 -1207 434 -1080V0ZM57 0V-39H665V0ZM57 -881V-920" +
        "H705V-881Z",
    ),
    'l' to Letter(
        ADVANCE_L,
        "M446 -1500V-39H617V0H66V-39H239V-1461H66V-1500Z",
    ),
)

/** How wide the word is at [size] with [spacing] ems more after each letter, rounded up as the text's width was. */
@Composable
internal fun brandLogoWidth(size: TextUnit, spacing: Float): Dp = with(LocalDensity.current) {
    ceil(wordWidth(size.toPx(), spacing)).toDp()
}

private fun wordWidth(px: Float, spacing: Float): Float =
    WORD.sumOf { LETTERS.getValue(it).advance } * px / UNITS_PER_EM + WORD.length * spacing * px

/**
 * «Coinfolio» in [color] at the type size [size], with [spacing] ems more after each letter, from the start of a
 * box as tall as the text's line was (its ascent and descent each rounded to whole pixels, as Android rounds a
 * font's metrics), which is at its right in a language read from the right; [modifier] gives its width. A screen
 * reader reads it as the text it was.
 */
@Composable
internal fun BrandLogo(color: Color, size: TextUnit, spacing: Float, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val px = with(density) { size.toPx() }
    val baseline = -(-ASCENT * px / UNITS_PER_EM).roundToInt().toFloat()
    val height = with(density) { (baseline + (DESCENT * px / UNITS_PER_EM).roundToInt()).toDp() }
    val letters = remember { WORD.map(LETTERS::getValue) }
    Spacer(
        modifier.height(height).semantics { text = AnnotatedString(WORD) }.drawBehind {
            val scale = px / UNITS_PER_EM
            val gap = spacing * px
            // As Android spaces letters: half the room before each letter and half after it.
            val before = if (layoutDirection == LayoutDirection.Rtl) this.size.width - wordWidth(px, spacing) else 0f
            var x = before + gap / 2
            for (letter in letters) {
                translate(x, baseline) {
                    scale(scale, scale, Offset.Zero) { drawPath(letter.path, color) }
                }
                x += letter.advance * scale + gap
            }
        },
    )
}
