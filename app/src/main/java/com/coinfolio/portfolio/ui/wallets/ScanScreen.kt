package com.coinfolio.portfolio.ui.wallets

import android.view.View
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.VogueType
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitIcon
import com.coinfolio.portfolio.ui.login.OutlinedLoginButton
import com.coinfolio.portfolio.ui.login.PrimaryLoginButton
import kotlin.math.abs

/** Whether the camera is [allowed] and has [failed], and why the code in sight is [refused], as a text of the app's. */
data class ScanState(
    val allowed: Boolean = false,
    val failed: Boolean = false,
    @StringRes val refused: Int? = null,
)

/** What the screen's buttons do: close it, type the address by hand, let the app use the camera. */
class ScanActions(val close: () -> Unit, val byHand: () -> Unit, val allow: () -> Unit)

/** Over the camera's picture the words stand on a shade of black, in either theme: the picture may be of any colour. */
private val SHADE = Color.Black.copy(alpha = 0.72f)
private const val WIDEST_DP = 420
private const val FRAME_SHARE = 0.72f
private const val CORNER_SHARE = 0.16f

/** The screen that reads an address: the picture of [camera], where to point it, and the way to do without. */
@Composable
fun ScanScreen(state: ScanState, actions: ScanActions, camera: () -> View) {
    val p = AuroraTheme.dark()
    val looking = state.allowed && !state.failed
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (looking) AndroidView({ camera() }, Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Close(p, actions.close)
            if (looking) {
                Frame(p, Modifier.fillMaxWidth().weight(1f))
            } else {
                Box(Modifier.fillMaxWidth().weight(1f), Alignment.Center) {
                    val said = if (state.failed) R.string.camera_failed else R.string.camera_why
                    Said(appText(said), p.text, Modifier.padding(28.dp))
                }
            }
            Below(state, p, actions, looking)
        }
    }
}

@Composable
private fun Close(p: AuroraTheme.Palette, close: () -> Unit) {
    val said = appText(R.string.close)
    Box(
        Modifier.padding(8.dp).size(48.dp).background(SHADE, CircleShape)
            .clickable(role = Role.Button, onClick = close).semantics { contentDescription = said },
        Alignment.Center,
    ) { KitIcon("back", p.text, Modifier.size(24.dp)) }
}

/** The corners of a square to bring the code into. */
@Composable
private fun Frame(p: AuroraTheme.Palette, modifier: Modifier) = Canvas(modifier) {
    val side = size.minDimension * FRAME_SHARE
    val start = Offset(center.x - side / 2, center.y - side / 2)
    for (x in 0..1) {
        for (y in 0..1) corner(start + Offset(x * side, y * side), side * CORNER_SHARE * inward(x), inward(y), p.gold)
    }
}

private fun inward(end: Int) = if (end == 0) 1f else -1f

private fun DrawScope.corner(at: Offset, across: Float, down: Float, color: Int) {
    val length = abs(across)
    drawLine(Color(color), at, at + Offset(across, 0f), 3.dp.toPx(), StrokeCap.Round)
    drawLine(Color(color), at, at + Offset(0f, length * down), 3.dp.toPx(), StrokeCap.Round)
}

/** Under the picture: where to point it, or what the code in sight is instead; and the buttons. */
@Composable
private fun Below(state: ScanState, p: AuroraTheme.Palette, actions: ScanActions, looking: Boolean) {
    Column(
        Modifier.fillMaxWidth().background(if (looking) SHADE else Color.Transparent)
            .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterHorizontally,
    ) {
        if (looking) {
            Said(appText(R.string.scan_point), p.text, bold = true)
            Said(
                appText(state.refused ?: R.string.scan_where),
                if (state.refused == null) p.muted else p.warning,
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Column(Modifier.widthIn(max = WIDEST_DP.dp)) {
            if (!looking && !state.failed) {
                PrimaryLoginButton(appText(R.string.camera_allow), true, p, "scan.allow", actions.allow)
            }
            OutlinedLoginButton(appText(R.string.add_address_by_hand), true, p, "scan.hand", actions.byHand)
        }
    }
}

@Composable
private fun Said(value: String, color: Int, modifier: Modifier = Modifier, bold: Boolean = false) {
    val style = VogueType.text(if (bold) 17.sp else 14.sp, if (bold) FontWeight.SemiBold else FontWeight.Normal)
    Text(value, modifier.widthIn(max = WIDEST_DP.dp), Color(color), style = style, textAlign = TextAlign.Center)
}
