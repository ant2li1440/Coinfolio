package com.coinfolio.portfolio.ui.unlocks

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.KitHairline
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitLine
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.KitSides
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitType
import com.coinfolio.portfolio.ui.wallets.WalletsLook

/** Space over a block of facts and over a button (dp). */
private const val BLOCK_DP = 18
private const val BUTTON_DP = 14

/** Something known of a schedule: what it is ([label]) and what it says ([value]). */
class UnlockFact(val label: String, val value: String)

/** Facts of one kind under a [title], with a word after them ([more]), if any. */
class UnlockFacts(val title: String, val facts: List<UnlockFact>, val more: String? = null)

/**
 * The page of a coin's schedule: its [name], the [blocks] of facts, what has to be known with them ([notes]), the
 * button that opens the project's page ([source]) and what is said last ([footer]).
 */
class UnlockCoinView(
    val name: String,
    val blocks: List<UnlockFacts>,
    val notes: List<String>,
    val source: PageAction,
    val footer: String,
)

/** [view] under its heading, as a part of the page. */
fun unlockPart(view: UnlockCoinView, look: WalletsLook): PagePart = object : PagePart {
    @Composable
    override fun Content() {
        val c = look.text
        Column(Modifier.fillMaxWidth()) {
            KitLabel(view.name, kitType(24.sp), c.ink)
            for (block in view.blocks) {
                KitOverline(block.title, c.muted, Modifier.padding(top = kitPixels(BLOCK_DP)))
                KitHairline(c.line)
                for (fact in block.facts) {
                    val label = KitLine(fact.label, kitType(13.sp), c.muted)
                    val value = KitLine(fact.value, kitType(14.sp, bold = true), c.ink)
                    KitSides(listOf(label), listOf(value), Modifier.semantics(mergeDescendants = true) {})
                    KitHairline(c.line)
                }
                block.more?.let { KitSpaced(it, 12.sp, c.muted) }
            }
            for (note in view.notes) KitSpaced(note, 13.sp, c.ink)
            KitPageAction(view.source, look.motion, Modifier.padding(top = kitPixels(BUTTON_DP)))
            KitSpaced(view.footer, 12.sp, c.muted)
        }
    }
}
