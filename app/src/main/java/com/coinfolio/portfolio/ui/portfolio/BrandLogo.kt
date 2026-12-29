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
 * «Capitaro» drawn from outlines instead of set in a font: the letters of Bodoni Moda Medium (SIL Open Font
 * License 1.1), taken from the font the logo used to be set in, so the app carries no font for its one word in
 * Bodoni. Outlines are in the font's units (2000 to the em), y down from the baseline; the font sets the word
 * without kerning.
 */

private const val WORD = "Capitaro"
private const val UNITS_PER_EM = 2000f

/** The font's ascent and descent (hhea), which made the text's line: its box is as tall. */
private const val ASCENT = 2250f
private const val DESCENT = 800f

/** How far each letter moves the next one on, in the font's units. */
private const val ADVANCE_C = 1436
private const val ADVANCE_O = 1125
private const val ADVANCE_I = 619
private const val ADVANCE_A = 1078
private const val ADVANCE_P = 1234
private const val ADVANCE_T = 690
private const val ADVANCE_R = 914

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
    'a' to Letter(
        ADVANCE_A,
        "M857 20Q805 20 762.5 3Q720 -14 694.5 -53Q669 -92 669 -156V-609Q669 -681 656.5 -747" +
        "Q644 -813 604.5 -855Q565 -897 485 -897Q441 -897 392.5 -887Q344 -877 302 -856.5" +
        "Q260 -836 233.5 -804.5Q207 -773 207 -729H160Q160 -783 197.5 -815.5Q235 -848 281 -848" +
        "Q330 -848 369.5 -818Q409 -788 409 -733Q409 -670 368.5 -640.5Q328 -611 281 -611" +
        "Q229 -611 193.5 -641.5Q158 -672 158 -729Q158 -779 189 -817Q220 -855 272.5 -881.5" +
        "Q325 -908 390.5 -922Q456 -936 524 -936Q666 -936 741 -889.5Q816 -843 844 -768.5Q872 -694 872 -609" +
        "V-120Q872 -87 884 -64Q896 -41 933 -41Q959 -41 991.5 -62Q1024 -83 1042 -118L1062 -85" +
        "Q1035 -39 982 -9.5Q929 20 857 20ZM373 20Q243 20 165.5 -46.5Q88 -113 88 -227Q88 -361 203.5 -437.5" +
        "Q319 -514 532 -514H762V-480H550Q465 -480 413.5 -443.5Q362 -407 338 -353.5Q314 -300 314 -246" +
        "Q314 -197 328.5 -152.5Q343 -108 374.5 -80Q406 -52 455 -52Q507 -52 555.5 -86.5" +
        "Q604 -121 636.5 -190.5Q669 -260 669 -365H692Q692 -250 654.5 -163.5Q617 -77 546 -28.5Q475 20 373 20" +
        "Z",
    ),
    'p' to Letter(
        ADVANCE_P,
        "M66 500V461H199V-881H66V-920H406V-632Q439 -774 521.5 -856Q604 -938 725 -938Q831 -938 925.5 -881" +
        "Q1020 -824 1079 -717Q1138 -610 1138 -460Q1138 -310 1079 -202.5Q1020 -95 925.5 -37.5Q831 20 725 20" +
        "Q605 20 522 -63Q439 -146 406 -287V461H537V500ZM680 -37Q752 -37 801.5 -86Q851 -135 876.5 -229.5" +
        "Q902 -324 902 -460Q902 -596 876.5 -690Q851 -784 801.5 -832.5Q752 -881 680 -881Q610 -881 547 -832" +
        "Q484 -783 445 -689Q406 -595 406 -460Q406 -325 445 -230Q484 -135 547 -86Q610 -37 680 -37Z",
    ),
    't' to Letter(
        ADVANCE_T,
        "M388 14Q302 14 258 -21.5Q214 -57 198 -111.5Q182 -166 182 -226V-1120Q233 -1120 293 -1138" +
        "Q353 -1156 389 -1180V-183Q389 -108 407 -81.5Q425 -55 468 -55Q514 -55 557.5 -95.5Q601 -136 629 -192" +
        "L662 -172Q623 -89 557 -37.5Q491 14 388 14ZM46 -881V-920H603V-881Z",
    ),
    'r' to Letter(
        ADVANCE_R,
        "M379 -428Q379 -520 397.5 -610Q416 -700 453 -774.5Q490 -849 547 -894Q604 -939 682 -939" +
        "Q741 -939 782 -915.5Q823 -892 844.5 -854.5Q866 -817 866 -774Q866 -718 831 -678Q796 -638 737 -638" +
        "Q679 -638 643 -672Q607 -706 607 -756Q607 -817 646.5 -850Q686 -883 737 -883Q773 -883 801.5 -868.5" +
        "Q830 -854 847 -829.5Q864 -805 864 -774H825Q825 -809 805.5 -837Q786 -865 752.5 -882" +
        "Q719 -899 677 -899Q617 -899 566.5 -859.5Q516 -820 479.5 -752.5Q443 -685 422.5 -601.5" +
        "Q402 -518 402 -428ZM402 -920V-39H548V0H66V-39H199V-881H66V-920Z",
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
 * «Capitaro» in [color] at the type size [size], with [spacing] ems more after each letter, from the start of a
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
