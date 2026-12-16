package com.coinfolio.portfolio

import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every colour the app sets text in reads at 4.5:1 or more (WCAG 2.x, normal-size text) on every surface of its
 * theme, light and dark. Left out: the disabled colour (inactive controls need no contrast) and gold, which the
 * app only draws lines and chart zones in, never text.
 */
class ContrastTest {
    private class Ink(val name: String, val colour: Int)

    private fun inks(p: AuroraTheme.Palette): List<Ink> = listOfNotNull(
        Ink("text", p.text), Ink("muted", p.muted), Ink("accent", p.accent), Ink("positive", p.positive),
        Ink("negative", p.negative), Ink("positiveText", p.positiveText), Ink("negativeText", p.negativeText),
        Ink("warning", p.warning), if (p.dark) null else Ink("LIGHT_MUTED", VogueTheme.LIGHT_MUTED),
    )

    private fun surfaces(p: AuroraTheme.Palette): List<Ink> = listOf(
        Ink("background", p.background), Ink("card", p.card), Ink("raised", p.raised),
    )

    private fun themes() = listOf("light" to AuroraTheme.light(), "dark" to AuroraTheme.dark())

    @Test fun everyTextColourReadsOnEverySurface() {
        val failing = themes().flatMap { (theme, p) ->
            inks(p).flatMap { ink ->
                surfaces(p).mapNotNull { on ->
                    val ratio = contrast(ink.colour, on.colour)
                    "$theme ${ink.name} on ${on.name}: %.2f".format(ratio).takeIf { ratio < MINIMUM }
                }
            }
        }
        assertEquals(emptyList<String>(), failing)
    }

    @Test fun textOnColouredGroundsReads() {
        for ((theme, p) in themes()) {
            assertTrue("$theme button text", contrast(p.primaryText, p.accent) >= MINIMUM)
            assertTrue("$theme gain on its ground", contrast(p.positive, p.successBackground) >= MINIMUM)
            assertTrue("$theme loss on its ground", contrast(p.negative, p.dangerBackground) >= MINIMUM)
        }
    }

    @Test fun theRatioIsWcags() {
        assertEquals(21.0, contrast(BLACK, WHITE), 0.01)
        assertEquals(1.0, contrast(WHITE, WHITE), 0.01)
        // #767676 on white is the classic lightest grey that still passes: 4.54.
        assertEquals(4.54, contrast(GREY, WHITE), 0.01)
    }

    private fun contrast(a: Int, b: Int): Double {
        val (dark, light) = listOf(luminance(a), luminance(b)).sorted()
        return (light + FLARE) / (dark + FLARE)
    }

    private fun luminance(colour: Int): Double {
        fun channel(shift: Int): Double {
            val v = (colour shr shift and BYTE) / MAX
            return if (v <= LINEAR_UNTIL) v / LINEAR_SLOPE else ((v + OFFSET) / (1 + OFFSET)).pow(GAMMA)
        }
        return RED * channel(RED_SHIFT) + GREEN * channel(GREEN_SHIFT) + BLUE * channel(0)
    }

    private companion object {
        const val MINIMUM = 4.5
        const val FLARE = 0.05
        const val BYTE = 0xFF
        const val MAX = 255.0
        const val LINEAR_UNTIL = 0.03928
        const val LINEAR_SLOPE = 12.92
        const val OFFSET = 0.055
        const val GAMMA = 2.4
        const val RED = 0.2126
        const val GREEN = 0.7152
        const val BLUE = 0.0722
        const val RED_SHIFT = 16
        const val GREEN_SHIFT = 8
        const val BLACK = 0xFF000000.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
        const val GREY = 0xFF767676.toInt()
    }
}
