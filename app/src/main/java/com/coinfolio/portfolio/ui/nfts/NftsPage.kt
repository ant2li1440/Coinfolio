package com.coinfolio.portfolio.ui.nfts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.DrawnRow
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.KitSwitch
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitRowTap
import com.coinfolio.portfolio.ui.kit.kitType
import com.coinfolio.portfolio.ui.wallets.WalletsLook

/*
 * «NFT» and «Отложенные NFT», drawn by Compose: what is said over the collectibles, then two of them in a row. It only
 * draws: NftScreen works out what is shown.
 */

/** Space between two tiles, round the text of one, over a button and under the last thing said (dp). */
private const val GAP_DP = 12
private const val TEXT_DP = 6
private const val BUTTON_DP = 9
private const val NAME_LINES = 2
private const val NAME_SP = 14
private const val GROUP_SP = 12

/**
 * A collectible in the list: its [name] and what it belongs to ([group]), its [picture], if it is to be shown. A
 * screen reader hears it as one, by [spoken]. A tap runs [open].
 */
class NftTile(
    val key: String,
    val name: String,
    val group: String,
    val spoken: String,
    val picture: NftPicture?,
    val open: Runnable,
)

/** Whether pictures are shown ([on]), said by [label], what turning it on means ([note]); a tap runs [turn]. */
class NftSwitch(val label: String, val on: Boolean, val note: String?, val turn: (Boolean) -> Unit)

/** What is over the collectibles: a [note], what did not answer ([error]), the [switch] and the [actions]. */
class NftsTop(val note: String, val error: String?, val switch: NftSwitch?, val actions: List<PageAction>)

/** [top] as a part of the page. */
fun nftsTopPart(top: NftsTop, look: WalletsLook): PagePart = object : PagePart {
    @Composable
    override fun Content() {
        val c = look.text
        Column(Modifier.fillMaxWidth().padding(bottom = kitPixels(GAP_DP))) {
            KitSpaced(top.note, 13.sp, c.muted)
            top.error?.let { KitSpaced(it, 12.sp, c.error) }
            top.switch?.let {
                KitSwitch(it.label, it.on, c.ink, it.turn, Modifier.fillMaxWidth())
                it.note?.let { note -> KitSpaced(note, 12.sp, c.muted) }
            }
            for (action in top.actions) {
                KitPageAction(action, look.motion, Modifier.padding(top = kitPixels(BUTTON_DP)))
            }
        }
    }
}

/** What is said under the collectibles: [lines], one after another. */
fun nftsFooterPart(lines: List<String>, look: WalletsLook): PagePart = object : PagePart {
    @Composable
    override fun Content() {
        Column(Modifier.fillMaxWidth()) { for (line in lines) KitSpaced(line, 12.sp, look.text.muted) }
    }
}

/** A row of the list: [first] and, unless it is the last alone, [second] beside it. */
class NftTilesRow(private val first: NftTile, private val second: NftTile?, private val look: WalletsLook) : DrawnRow {
    override val key: Any get() = first.key

    @Composable
    override fun Content() {
        Row(Modifier.fillMaxWidth()) {
            Tile(first, look, Modifier.weight(1f))
            Spacer(Modifier.width(GAP_DP.dp))
            if (second == null) Spacer(Modifier.weight(1f)) else Tile(second, look, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Tile(tile: NftTile, look: WalletsLook, modifier: Modifier) {
    val touch = Modifier.kitRowTap(look.rows, look.motion.asBoolean) { tile.open.run() }
        .semantics { contentDescription = tile.spoken }
    Column(modifier.then(touch)) {
        Framed(tile.name, tile.picture, look, Modifier.fillMaxWidth().aspectRatio(1f))
        Column(Modifier.fillMaxWidth().padding(horizontal = TEXT_DP.dp, vertical = TEXT_DP.dp)) {
            Line(tile.name, NAME_SP, look.text.ink, NAME_LINES)
            Line(tile.group, GROUP_SP, look.text.muted, 1)
        }
    }
}

/** A text on [lines] lines at most: names are as long as their makers like. */
@Composable
private fun Line(text: String, size: Int, color: Int, lines: Int) {
    Text(
        text, Modifier.fillMaxWidth(), Color(color), maxLines = lines, overflow = TextOverflow.Ellipsis,
        style = kitType(size.sp, bold = lines > 1),
    )
}
