package com.coinfolio.portfolio.ui.asset

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.VogueTheme
import com.coinfolio.portfolio.VogueType
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitWholeWords
import com.coinfolio.portfolio.ui.kit.PagePart

/** Colours of the coin page; the activity passes its current palette. */
data class AssetColors(val text: Int, val muted: Int, val line: Int, val pressed: Int, val positive: Int,
                       val negative: Int) {
    fun of(tone: Tone): Int = when (tone) {
        Tone.TEXT -> text; Tone.MUTED -> muted; Tone.POSITIVE -> positive; Tone.NEGATIVE -> negative
    }

    companion object {
        /** Same colours the View version used (Appearance.updatePalette). */
        @JvmStatic fun from(p: AuroraTheme.Palette) = AssetColors(
            text = p.text, muted = if (p.dark) p.muted else VogueTheme.LIGHT_MUTED, line = p.border,
            pressed = p.raised, positive = p.positiveText, negative = p.negativeText,
        )
    }
}

/**
 * The Compose parts of a coin's page: the statement (figures under the hero) and, on the operations tab, the
 * ledger, as parts of the page ([PagePart]). One instance per activity; both parts show the model's state as it
 * changes, in the colours of the palette the page was last drawn in ([show]).
 */
class AssetHost(private val model: AssetViewModel,
                private val openPurchase: (Portfolio.Purchase) -> Unit,
                private val openOperation: (Portfolio.BalanceOperation) -> Unit,
                private val openEstimate: (String) -> Unit = {}) {
    private val colors = mutableStateOf<AssetColors?>(null)

    val statement: PagePart = part { state, c -> Statement(state, c) }
    val ledger: PagePart = part { state, c -> Ledger(state, c, openPurchase, openOperation, openEstimate) }

    private fun part(body: @Composable (AssetUiState, AssetColors) -> Unit) = object : PagePart {
        @Composable
        override fun Content() {
            val state by model.state.collectAsStateWithLifecycle()
            colors.value?.let { body(state, it) }
        }
    }

    /** The parts are drawn in [palette]'s colours. */
    fun show(palette: AuroraTheme.Palette) {
        colors.value = AssetColors.from(palette)
    }
}

@Composable
fun Statement(state: AssetUiState, c: AssetColors) {
    Column(Modifier.fillMaxWidth()) {
        if (state.statement.isNotEmpty()) Rule(c)
        for ((left, right) in state.statement) {
            Row(Modifier.fillMaxWidth()) {
                FigureCell(left, c, Modifier.weight(1f))
                FigureCell(right, c, Modifier.weight(1f))
            }
            Rule(c)
        }
        state.warning?.let { Note(appText(it), 12, c.negative) }
        if (state.tab == AssetTab.OVERVIEW) state.note?.let { Note(appText(it), 14, c.muted) }
    }
}

@Composable
private fun FigureCell(figure: Figure, c: AssetColors, modifier: Modifier) {
    Column(modifier.padding(top = 10.dp, bottom = 10.dp, end = 8.dp)) {
        KitWholeWords(appText(figure.label).uppercase(Texts.locale()), VogueType.overline(), c.muted)
        Text(figure.value, style = VogueType.text(15.sp, FontWeight.SemiBold), color = Color(c.of(figure.tone)),
            modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
fun Ledger(state: AssetUiState, c: AssetColors, openPurchase: (Portfolio.Purchase) -> Unit,
           openOperation: (Portfolio.BalanceOperation) -> Unit, openEstimate: (String) -> Unit = {}) {
    if (state.tab != AssetTab.OPERATIONS) return
    Column(Modifier.fillMaxWidth()) {
        state.note?.let { Note(appText(it), 14, c.muted) }
        for (line in state.ledger) {
            LedgerRow(line, c) {
                line.purchase?.let(openPurchase)
                line.operation?.let(openOperation)
                line.estimate?.let(openEstimate)
            }
            Rule(c)
        }
    }
}

/** Type and date on the left, amount and detail on the right. */
@Composable
private fun LedgerRow(line: LedgerLine, c: AssetColors, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val context = LocalContext.current
    val title = appText(line.title)
    val description = line.description(context)
    val detail = line.detail.said(context)
    // A trade an exchange told is read, not opened.
    val touch = if (!line.opens) Modifier else Modifier
        .background(if (pressed) Color(c.pressed) else Color.Transparent, RoundedCornerShape(16.dp))
        .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .then(touch)
            .clearAndSetSemantics {
                contentDescription = description
                testTag = "ledger." + line.key
                if (line.opens) {
                    role = Role.Button
                    onClick { onClick(); true }
                }
            }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = VogueType.text(14.sp, FontWeight.SemiBold), color = Color(c.text))
            Text(line.mark?.let { line.date + " · " + it.said(context) } ?: line.date,
                style = VogueType.text(12.sp), color = Color(c.muted))
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(line.amount, style = VogueType.text(14.sp, FontWeight.SemiBold), color = Color(c.of(line.tone)),
                textAlign = TextAlign.End)
            if (detail.isNotEmpty()) {
                Text(detail, style = VogueType.text(12.sp), color = Color(c.muted),
                    textAlign = TextAlign.End)
            }
        }
    }
}

@Composable
private fun Note(text: String, size: Int, color: Int) {
    Text(text, style = VogueType.text(size.sp), color = Color(color),
        modifier = Modifier.padding(vertical = 5.dp))
}

@Composable
private fun Rule(c: AssetColors) {
    Box(Modifier.fillMaxWidth().height(0.75.dp).background(Color(c.line)))
}
