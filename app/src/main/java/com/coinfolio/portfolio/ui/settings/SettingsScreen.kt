package com.coinfolio.portfolio.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.VogueTheme
import com.coinfolio.portfolio.VogueType
import com.coinfolio.portfolio.ui.kit.KitIcon
import com.coinfolio.portfolio.ui.kit.PagePart

/** Colours of the settings list; the activity passes its current palette. */
data class SettingsColors(val text: Int, val muted: Int, val accent: Int, val line: Int, val pressed: Int,
                          val positive: Int, val negative: Int) {
    fun of(tone: Tone): Int = when (tone) {
        Tone.MUTED -> muted; Tone.ACCENT -> accent; Tone.POSITIVE -> positive; Tone.NEGATIVE -> negative
    }

    companion object {
        /** Same colours the View version used (Appearance.updatePalette). */
        @JvmStatic fun from(p: AuroraTheme.Palette) = SettingsColors(
            text = p.text, muted = if (p.dark) p.muted else VogueTheme.LIGHT_MUTED, accent = p.accent, line = p.border,
            pressed = p.raised, positive = p.positiveText, negative = p.negativeText,
        )
    }
}

/** The settings list of the activity, as a part of the «Настройки» page drawn as one Compose view. */
class SettingsHost(private val viewModel: SettingsViewModel,
                   private val pressMotion: () -> Boolean, private val open: (SettingsItem) -> Unit) {
    /** The list in [palette], for a page drawn anew (the settings are read again). */
    fun part(palette: AuroraTheme.Palette): PagePart {
        val colors = SettingsColors.from(palette)
        viewModel.refresh()
        return object : PagePart {
            @Composable
            override fun Content() {
                val state by viewModel.state.collectAsStateWithLifecycle()
                SettingsList(state, colors, pressMotion(), open)
            }
        }
    }
}

@Composable
fun SettingsList(state: SettingsUiState, colors: SettingsColors, motion: Boolean, open: (SettingsItem) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        for (row in state.rows) {
            SettingsRowView(row, colors, motion) { open(row.item) }
            Box(Modifier.fillMaxWidth().height(0.75.dp).background(Color(colors.line)))
        }
    }
}

@Composable
private fun SettingsRowView(row: SettingsRow, colors: SettingsColors, motion: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val target = if (motion && pressed) .97f else 1f
    val scale by animateFloatAsState(target, tween(if (pressed) 120 else 150), label = "press")
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .background(if (pressed) Color(colors.pressed) else Color.Transparent, RoundedCornerShape(16.dp))
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .testTag("settings." + row.item.name.lowercase())
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(row.glyph, colors.accent, Modifier.size(30.dp))
        Column(Modifier.weight(1f).padding(start = 8.dp, end = 5.dp)) {
            Text(Texts.get(context, row.title), style = VogueType.text(15.sp, FontWeight.SemiBold),
                color = Color(colors.text))
            Text(row.subtitle.said(context), style = VogueType.text(12.sp), color = Color(colors.of(row.tone)),
                modifier = Modifier.padding(top = 3.dp))
        }
        Glyph("chevron", colors.text, Modifier.size(width = 20.dp, height = 32.dp))
    }
}

/** Decorative here: the row carries the meaning. */
@Composable
private fun Glyph(name: String, color: Int, modifier: Modifier) = KitIcon(name, color, modifier)
