package com.coinfolio.portfolio.ui.login

import android.content.Context
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.I18n
import com.coinfolio.portfolio.VogueType

/**
 * The signed-out card: what the app is for and the Google sign-in button. The page's mountain
 * header above it stays a View. One instance per activity, reused across rebuilds.
 */
class LoginHost(context: Context, private val model: LoginViewModel, private val signIn: () -> Unit,
                private val showMessage: (String) -> Unit) {
    private val palette = mutableStateOf<AuroraTheme.Palette?>(null)

    val view: ComposeView = ComposeView(context).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            LaunchedEffect(state.message) {
                state.message?.let {
                    showMessage(it)
                    model.messageShown()
                }
            }
            palette.value?.let { LoginCard(state, it, signIn) }
        }
    }

    /** Places the card at the end of [parent], 12dp below the header, as the View card was. */
    fun attach(parent: ViewGroup, colors: AuroraTheme.Palette) {
        palette.value = colors
        (view.parent as? ViewGroup)?.removeView(view)
        val size = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        size.topMargin = (12 * view.resources.displayMetrics.density).toInt()
        parent.addView(view, size)
    }
}

@Composable
fun LoginCard(state: LoginUiState, p: AuroraTheme.Palette, signIn: () -> Unit) {
    val muted = if (p.dark) p.muted else 0xff5f6880.toInt()
    Column(
        Modifier.fillMaxWidth()
            .background(Color(p.card), RoundedCornerShape(12.dp))
            .border(0.75.dp, Color(p.border), RoundedCornerShape(12.dp))
            .padding(16.dp),
    ) {
        Text(I18n.tr("Все ваши активы в одном месте")!!, style = VogueType.figure(29.sp, FontWeight.SemiBold)
            .copy(letterSpacing = (-0.01).em), color = Color(p.text), modifier = Modifier.padding(vertical = 5.dp))
        Text(I18n.tr("Войдите, чтобы открыть личный портфель, покупки и историю стоимости.")!!,
            style = VogueType.text(14.sp), color = Color(muted), modifier = Modifier.padding(vertical = 5.dp))
        GoogleButton(!state.busy, p, muted, signIn)
    }
}

/** The filled primary button of the app (MainActivity.primaryButton), in Compose. */
@Composable
private fun GoogleButton(enabled: Boolean, p: AuroraTheme.Palette, muted: Int, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(14.dp)
    val fill = when {
        !enabled -> Modifier.background(Color(p.raised), shape).border(0.75.dp, Color(p.border), shape)
        pressed -> Modifier.background(Color(p.primaryPressed), shape)
        else -> Modifier.background(Brush.linearGradient(listOf(Color(p.primaryStart), Color(p.primaryEnd))), shape)
    }
    Box(
        Modifier.padding(vertical = 4.dp).fillMaxWidth().heightIn(min = 48.dp).then(fill)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .testTag("login.google")
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(I18n.tr("Войти через Google")!!, style = VogueType.text(14.sp, FontWeight.SemiBold)
            .copy(letterSpacing = 0.02.em), color = Color(if (enabled) p.primaryText else muted))
    }
}
