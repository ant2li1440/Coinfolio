package com.coinfolio.portfolio.ui.wallets

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitBrandSign
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitType
import com.coinfolio.portfolio.ui.portfolio.SectionRow

/*
 * The page that connects a wallet of one kind: its sign and name, the ways to connect it, what to do step by step, what
 * the app never asks for, and the wallets of the kind connected already. It only draws: WalletPages works out the rest.
 */

/** The sign over the wallet's name, the space above it and between it, the name and the button (dp). */
private const val SIGN_DP = 64
private const val SIGN_TOP_DP = 16
private const val NAME_TOP_DP = 12
private const val BUTTON_TOP_DP = 16

/** The width a step's number takes, the space above a step and above what the steps do not reach (dp). */
private const val NUMBER_DP = 24
private const val STEP_DP = 6
private const val LIMIT_DP = 10

/**
 * How a wallet is connected: its [buttons], the main one first; that its app's answer is waited for ([status]), when it
 * is; what to do in turn ([steps]); what a way does not tell ([limit]); and what to do with a wallet on a computer or
 * another phone ([elsewhere]), when the steps are for one on this phone.
 */
class ConnectWays(
    val buttons: List<PageAction>,
    val status: String?,
    val steps: List<String>,
    val limit: String?,
    val elsewhere: List<String> = emptyList(),
)

/**
 * The page that connects a wallet: its [kind], the [ways] to connect it, what is said of it ([notes]), and the wallets
 * of this kind [connected] already.
 */
class ConnectView(
    val kind: WalletKind,
    val ways: ConnectWays,
    val notes: List<String>,
    val connected: List<SectionRow>,
)

/** The page that connects a wallet of a kind under its heading, for the page's Compose view. */
object ConnectPage {
    /** The part that shows [view]. */
    fun part(view: ConnectView, look: WalletsLook): PagePart = object : PagePart {
        @Composable
        override fun Content() {
            Column(Modifier.fillMaxWidth()) {
                Kind(view.kind, look)
                val place = Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP))
                val ways = view.ways
                for (button in ways.buttons) KitPageAction(button, look.motion, place)
                ways.status?.let { KitSpaced(it, 13.sp, look.text.positive) }
                Rows(appText(R.string.connected_wallets), view.connected, look)
                WalletsHeading(appText(R.string.connect_steps), look)
                ways.steps.forEachIndexed { index, step -> Step(index + 1, step, look) }
                ways.limit?.let {
                    KitLabel(it, kitType(13.sp), look.text.muted, Modifier.fillMaxWidth().padding(top = LIMIT_DP.dp))
                }
                if (ways.elsewhere.isNotEmpty()) WalletsHeading(appText(R.string.wallet_elsewhere), look)
                ways.elsewhere.forEachIndexed { index, step -> Step(index + 1, step, look) }
                WalletsHeading(appText(R.string.connect_safety), look)
                for (note in view.notes) KitSpaced(note, 13.sp, look.text.muted)
            }
        }
    }
}

/** The wallet's sign over its name and over «Только чтение», in the middle of the page. */
@Composable
private fun Kind(kind: WalletKind, look: WalletsLook) {
    val c = look.text
    Column(
        Modifier.fillMaxWidth().padding(top = SIGN_TOP_DP.dp, bottom = BUTTON_TOP_DP.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        KitBrandSign(kind.brand, SIGN_DP, c.line, c.muted)
        KitLabel(kind.title, kitType(26.sp), c.ink, Modifier.padding(top = NAME_TOP_DP.dp), align = TextAlign.Center)
        KitOverline(appText(R.string.read_only), c.positive, align = TextAlign.Center)
    }
}

/** The step [number] of connecting the wallet. */
@Composable
private fun Step(number: Int, step: String, look: WalletsLook) {
    Row(Modifier.fillMaxWidth().padding(top = STEP_DP.dp)) {
        KitLabel("$number", kitType(14.sp, bold = true), look.text.positive, Modifier.width(NUMBER_DP.dp))
        KitLabel(step, kitType(14.sp), look.text.ink, Modifier.weight(1f))
    }
}
