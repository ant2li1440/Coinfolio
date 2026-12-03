package com.coinfolio.portfolio.ui.settings

import android.content.Context
import android.view.View
import android.view.ViewGroup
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coinfolio.portfolio.AuroraIconView
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.I18n
import com.coinfolio.portfolio.VogueType

/** Colours of the settings list; the activity passes its current palette. */
data class SettingsColors(val text: Int, val muted: Int, val accent: Int, val line: Int, val pressed: Int,
                          val positive: Int, val negative: Int) {
    fun of(tone: Tone): Int = when (tone) {
        Tone.MUTED -> muted; Tone.ACCENT -> accent; Tone.POSITIVE -> positive; Tone.NEGATIVE -> negative
    }

    companion object {
        /** Same colours the View version used (MainActivity.updatePalette). */
        @JvmStatic fun from(p: AuroraTheme.Palette) = SettingsColors(
            text = p.text, muted = if (p.dark) p.muted else 0xff5f6880.toInt(), accent = p.accent, line = p.border,
            pressed = p.raised, positive = p.positiveText, negative = p.negativeText,
        )
    }
}

/**
 * Hosts the settings list in the activity's View layout. One view per activity: it is
 * detached before each rebuild and attached to the new page.
 */
class SettingsHost(context: Context, private val viewModel: SettingsViewModel,
                   private val pressMotion: () -> Boolean, private val open: (SettingsItem) -> Unit) {
    private val colors = mutableStateOf<SettingsColors?>(null)

    val view: ComposeView = ComposeView(context).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            colors.value?.let { SettingsList(state, it, pressMotion(), open) }
        }
    }

    /** Called on every rebuild of the page: new palette, re-read settings. */
    fun attach(parent: ViewGroup, palette: AuroraTheme.Palette) {
        (view.parent as? ViewGroup)?.removeView(view)
        colors.value = SettingsColors.from(palette)
        viewModel.refresh()
        val size = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        parent.addView(view, size)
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
            Text(I18n.tr(row.title)!!, style = VogueType.text(15.sp, FontWeight.SemiBold), color = Color(colors.text))
            Text(I18n.tr(row.subtitle)!!, style = VogueType.text(12.sp), color = Color(colors.of(row.tone)),
                modifier = Modifier.padding(top = 3.dp))
        }
        Glyph("chevron", colors.text, Modifier.size(width = 20.dp, height = 32.dp))
    }
}

/** The app's line icons are a View; decorative here, the row carries the meaning. */
@Composable
private fun Glyph(name: String, color: Int, modifier: Modifier) {
    key(name) {
        AndroidView(
            factory = { c -> AuroraIconView(c, name, color).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                isClickable = false
                isFocusable = false
            } },
            update = { it.setIconColor(color) },
            modifier = modifier,
        )
    }
}
