package com.coinfolio.portfolio.ui.security

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.VogueType
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitIcon
import com.coinfolio.portfolio.ui.login.PrimaryLoginButton
import com.coinfolio.portfolio.ui.login.loginMuted

/**
 * What is seen of the locked app: its name, that it is locked, [why] the phone could not tell its owner, if it said so,
 * and «Разблокировать», which has the phone [ask] again. Nothing of the portfolio is here.
 */
@Composable
fun LockScreen(p: AuroraTheme.Palette, why: String?, ask: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color(p.background)).systemBarsPadding(), Alignment.Center) {
        Column(
            Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(28.dp),
            Arrangement.spacedBy(14.dp),
            Alignment.CenterHorizontally,
        ) {
            KitIcon("lock", p.accent, Modifier.size(56.dp))
            Said(appText(R.string.app_name), VogueType.figure(40.sp, FontWeight.SemiBold), p.text)
            Said(appText(R.string.lock_title), VogueType.text(15.sp), loginMuted(p))
            why?.let { Said(it, VogueType.text(14.sp), p.negativeText) }
            PrimaryLoginButton(appText(R.string.lock_open), true, p, "lock.open", ask)
        }
    }
}

@Composable
private fun Said(value: String, style: androidx.compose.ui.text.TextStyle, color: Int) =
    Text(value, style = style, color = Color(color), textAlign = TextAlign.Center)
