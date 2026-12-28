package com.coinfolio.portfolio.ui.login

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.VogueTheme
import com.coinfolio.portfolio.VogueType
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.FIGURE_SPACING
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.spaced

/**
 * The signed-out card: what the app is for, the Google sign-in button and sign-in by a link sent by email, as a part
 * of the sign-in page drawn as one Compose view, under the page's picture. One instance per activity, reused across
 * rebuilds.
 */
class LoginHost(private val model: LoginViewModel, private val signIn: () -> Unit, private val emailLink: () -> Unit,
                private val showMessage: (String) -> Unit, private val onboarding: Onboarding,
                private val privacy: () -> Unit) {
    /**
     * The card in [colors], 12dp under the picture over it, as the card in its own Compose view was: the margin cut to
     * whole pixels, the card cut at its edges.
     */
    fun part(colors: AuroraTheme.Palette): PagePart = object : PagePart {
        @Composable
        override fun Content() {
            val state by model.state.collectAsStateWithLifecycle()
            val context = LocalContext.current
            LaunchedEffect(state.message) {
                state.message?.let {
                    showMessage(it.said(context))
                    model.messageShown()
                }
            }
            val top = with(LocalDensity.current) { (CARD_TOP * density).toInt().toDp() }
            // Cut at the card's edges, as its own Compose view cut it: its rounded corners' edge is drawn as it was.
            Box(Modifier.padding(top = top).clipToBounds(), propagateMinConstraints = true) {
                if (onboarding.seen) LoginCard(state, colors, signIn, emailLink)
                else OnboardingCard(onboarding, colors, privacy)
            }
        }
    }

    private companion object {
        const val CARD_TOP = 12
    }
}

@Composable
fun LoginCard(state: LoginUiState, p: AuroraTheme.Palette, signIn: () -> Unit, emailLink: () -> Unit) {
    val muted = loginMuted(p)
    LoginCardFrame(p) {
        Text(appText(R.string.all_assets_in_one_place), style = VogueType.figure(29.sp, FontWeight.SemiBold)
            .copy(letterSpacing = spaced(FIGURE_SPACING.em)),
            color = Color(p.text), modifier = Modifier.padding(vertical = 5.dp))
        Text(appText(R.string.sign_in_to_open_portfolio),
            style = VogueType.text(14.sp), color = Color(muted), modifier = Modifier.padding(vertical = 5.dp))
        PrimaryLoginButton(appText(R.string.sign_in_with_google), !state.busy, p, "login.google", signIn)
        OutlinedLoginButton(appText(R.string.sign_in_by_email_link), !state.busy, p, "login.email", emailLink)
    }
}

/** The muted text colour of the sign-in page's cards. */
internal fun loginMuted(p: AuroraTheme.Palette): Int = if (p.dark) p.muted else VogueTheme.LIGHT_MUTED

/** The card of the sign-in page: the sign-in card or, before it, the onboarding cards. */
@Composable
internal fun LoginCardFrame(p: AuroraTheme.Palette, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .background(Color(p.card), RoundedCornerShape(12.dp))
            .border(0.75.dp, Color(p.border), RoundedCornerShape(12.dp))
            .padding(16.dp),
        content = content,
    )
}

/** The filled primary button of the app (MainActivity.primaryButton), in Compose: [label], tagged [tag]. */
@Composable
internal fun PrimaryLoginButton(label: String, enabled: Boolean, p: AuroraTheme.Palette, tag: String,
                                onClick: () -> Unit) {
    val muted = loginMuted(p)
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
            .testTag(tag)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = VogueType.text(14.sp, FontWeight.SemiBold)
            .copy(letterSpacing = spaced(0.02.em)), color = Color(if (enabled) p.primaryText else muted))
    }
}

/** The outlined button of the app's pages (ViewKit.pageButtonLook(0)), in Compose: [label], tagged [tag]. */
@Composable
internal fun OutlinedLoginButton(label: String, enabled: Boolean, p: AuroraTheme.Palette, tag: String,
                                 onClick: () -> Unit) {
    val muted = loginMuted(p)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(14.dp)
    val surface = if (pressed && enabled) p.raised else p.background
    Box(
        Modifier.padding(vertical = 4.dp).fillMaxWidth().heightIn(min = 48.dp)
            .background(Color(surface), shape).border(0.75.dp, Color(p.border), shape)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = VogueType.text(14.sp, FontWeight.SemiBold)
            .copy(letterSpacing = spaced(0.02.em)), color = Color(if (enabled) p.text else muted))
    }
}
