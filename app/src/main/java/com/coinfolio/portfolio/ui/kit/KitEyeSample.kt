package com.coinfolio.portfolio.ui.kit

import android.graphics.drawable.Drawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.Texts
import java.util.function.BooleanSupplier

/**
 * The colours of the example of a page with the eye closed ([KitEyeSamples]): the [surface] it is on, a coin's
 * [gain] and the pill under the gain for all time ([gainSurface]), as the pages show them whether or not the amounts
 * are hidden now.
 */
class EyeSampleLook(val surface: Drawable, val gain: Int, val gainSurface: Int)

/** The example is this far under the text above it and over the choices below. */
private const val ENDS_DP = 8

/** The example's own margins, its value's and coin's lines, and a coin's disc. */
private const val SIDE_DP = 16
private const val EDGE_DP = 12
private const val VALUE_LINE_DP = 44
private const val COIN_LINE_DP = 48
private const val DISC_DP = 32
private const val AFTER_DISC_DP = 10

/** The sizes of the value (as ViewKit.text counts them), of a coin's ticker and value, and of its name and result. */
private const val VALUE_SP = 26
private const val COIN_SP = 15
private const val SMALL_SP = 11

/** A made-up portfolio: up by so much, and its one coin by so much, in percent. */
private const val GAIN = 15.25
private const val COIN_GAIN = 16.56

private const val HIDDEN = "••••"

/** The example of a page with the eye closed, for a form that asks what the eye hides. */
object KitEyeSamples {
    /** What the example is tagged, for a test to find it. */
    const val TAG = "eye-sample"

    /**
     * A small home page of a made-up portfolio with the eye closed: its amounts are hidden, and its percents left or
     * hidden with them, as the row of [choices] chosen now says ([leaves] is the row that leaves the percents). It is
     * drawn again as another is chosen. A screen reader hears it as one picture, told in words.
     */
    @JvmStatic
    fun part(choices: FormChoices, leaves: Int): FormPart = object : FormPart(ENDS_DP, ENDS_DP) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) = EyeSample(look, choices.chosen == leaves)
    }
}

@Composable
private fun EyeSample(look: FormLook, percents: Boolean) {
    val context = LocalContext.current
    val said = Texts.get(context, if (percents) R.string.eye_sample_amounts else R.string.eye_sample_all)
    val surface = look.sample.surface
    Column(
        Modifier
            .fillMaxWidth()
            .then(TakesAllRoom)
            .clearAndSetSemantics {
                contentDescription = said
                testTag = KitEyeSamples.TAG
            }
            .drawBehind {
                surface.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                drawIntoCanvas { surface.draw(it.nativeCanvas) }
            }
            .padding(horizontal = kitPixels(SIDE_DP), vertical = kitPixels(EDGE_DP)),
    ) {
        KitOverline(Texts.get(context, R.string.portfolio_value), look.muted)
        Row(Modifier.fillMaxWidth().heightIn(min = kitPixels(VALUE_LINE_DP)), verticalAlignment = KitCenterVertically) {
            KitLabel(HIDDEN, kitType(kitViewSize(VALUE_SP)), look.ink, Modifier.weight(1f))
            Canvas(Modifier.size(kitPixels(DISC_DP))) { drawEye(Color(look.accent), hidden = true, compact = true) }
        }
        KitResult(
            KitResultLook(
                "↗ " + if (percents) Formats.signedPercent(GAIN) else HIDDEN,
                Texts.get(context, R.string.all_time, HIDDEN),
                if (percents) look.sample.gain else look.muted,
                look.muted,
                look.sample.gainSurface.takeIf { percents },
            ),
        )
        CoinLine(look, percents)
    }
}

/** The portfolio's one coin, as its row on the home page: its sign and name, and its value over its result. */
@Composable
private fun CoinLine(look: FormLook, percents: Boolean) {
    val coin = kitType(kitViewSize(COIN_SP), bold = true)
    val small = kitType(kitViewSize(SMALL_SP))
    Row(
        Modifier.fillMaxWidth().padding(top = kitPixels(ENDS_DP)).heightIn(min = kitPixels(COIN_LINE_DP)),
        verticalAlignment = KitCenterVertically,
    ) {
        Box(Modifier.size(kitPixels(DISC_DP)), contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) { drawCircle(Color(look.raised)) }
            KitOneLine("₿", coin, look.accent)
        }
        Column(Modifier.weight(1f).padding(start = kitPixels(AFTER_DISC_DP))) {
            KitOneLine("BTC", coin, look.ink)
            KitOneLine("Bitcoin", small, look.muted)
        }
        Column(Modifier.weight(1f)) {
            KitOneLine(HIDDEN, coin, look.ink, align = TextAlign.End)
            val result = "$HIDDEN · " + if (percents) Formats.signedPercent(COIN_GAIN) else HIDDEN
            KitOneLine(result, small, if (percents) look.sample.gain else look.muted, align = TextAlign.End)
        }
    }
}
