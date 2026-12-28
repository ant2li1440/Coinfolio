package com.coinfolio.portfolio.ui.nfts

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitHairline
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitType
import com.coinfolio.portfolio.ui.wallets.WalletsLook

/*
 * The page of one collectible, drawn by Compose. It only draws: NftScreen works out what is shown.
 */

/** The picture's side, the space over a block and round a fact (dp). */
private const val PICTURE_DP = 240
private const val BLOCK_DP = 14
private const val FACT_DP = 7

/** Something known of an item: what it is ([label]) and what it says ([value]). */
class NftFact(val label: String, val value: String)

/** Why an item was put apart ([reasons]), under a [title], and what to beware of ([warning]), if anything. */
class NftDoubts(val title: String, val reasons: List<String>, val warning: String?)

/** How an item looks: its [name], its [picture] if it is shown, and the button that shows it otherwise ([show]). */
class NftFace(val name: String, val picture: NftPicture?, val show: PageAction?)

/**
 * The page of an item: its [face], the [doubts] of it, if any, the [facts], its maker's words of it ([about], empty
 * for none), the button that moves its collection ([move]) and what is said last ([footer]).
 */
class NftView(
    val face: NftFace,
    val doubts: NftDoubts?,
    val facts: List<NftFact>,
    val about: String,
    val move: PageAction,
    val footer: List<String>,
)

/** [view] under its heading, as a part of the page. */
fun nftPart(view: NftView, look: WalletsLook): PagePart = object : PagePart {
    @Composable
    override fun Content() {
        val c = look.text
        Column(Modifier.fillMaxWidth()) {
            Face(view.face, look)
            view.doubts?.let { Doubts(it, look) }
            KitHairline(c.line)
            for (fact in view.facts) Fact(fact, look)
            if (view.about.isNotEmpty()) {
                KitOverline(appText(R.string.nft_about), c.muted, Modifier.padding(top = kitPixels(BLOCK_DP)))
                KitSpaced(view.about, 13.sp, c.ink)
            }
            KitPageAction(view.move, look.motion, Modifier.padding(top = kitPixels(BLOCK_DP)))
            for (line in view.footer) KitSpaced(line, 12.sp, c.muted)
        }
    }
}

@Composable
private fun Face(face: NftFace, look: WalletsLook) {
    var failed by remember(face) { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth(), Alignment.Center) {
        Framed(face.name, face.picture, look, Modifier.size(PICTURE_DP.dp)) { failed = true }
    }
    if (failed) KitSpaced(appText(R.string.nft_picture_failed), 12.sp, look.text.muted)
    face.show?.let { KitPageAction(it, look.motion, Modifier.padding(top = kitPixels(BLOCK_DP))) }
    KitLabel(
        face.name, kitType(22.sp), look.text.ink,
        Modifier.padding(top = kitPixels(BLOCK_DP), bottom = kitPixels(FACT_DP)),
    )
}

@Composable
private fun Doubts(doubts: NftDoubts, look: WalletsLook) {
    val c = look.text
    KitHairline(c.line)
    KitSpaced(doubts.title, 14.sp, if (doubts.warning == null) c.ink else c.error, bold = true)
    for (reason in doubts.reasons) KitSpaced(reason, 13.sp, c.ink)
    doubts.warning?.let { KitSpaced(it, 12.sp, c.muted) }
}

/** What it is over what it says: an identifier is longer than half of a line. A screen reader hears both as one. */
@Composable
private fun Fact(fact: NftFact, look: WalletsLook) {
    val c = look.text
    val whole = Modifier.semantics(mergeDescendants = true) {}
    Column(whole.fillMaxWidth().padding(vertical = kitPixels(FACT_DP))) {
        KitLabel(fact.label, kitType(12.sp), c.muted)
        KitLabel(fact.value, kitType(14.sp, bold = true), c.ink)
    }
    KitHairline(c.line)
}
