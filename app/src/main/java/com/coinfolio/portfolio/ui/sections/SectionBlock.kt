package com.coinfolio.portfolio.ui.sections

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.HomeSection
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitHairline
import com.coinfolio.portfolio.ui.kit.KitIcon
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.KitSwitch
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitRowTap
import com.coinfolio.portfolio.ui.kit.kitType
import com.coinfolio.portfolio.ui.wallets.WalletsLook

/** A [section], whether its row is on the home page ([shown]), what turns that ([turn]) and what [open]s its page. */
class SectionBlock(
    val section: HomeSection,
    val shown: Boolean,
    val turn: (Boolean) -> Unit,
    val open: () -> Unit,
)

/** The page «Разделы» under its heading: what it is for, then a block for each section. */
@Composable
fun Sections(blocks: List<SectionBlock>, look: WalletsLook) {
    Column(Modifier.fillMaxWidth()) {
        KitSpaced(appText(R.string.sections_note), 13.sp, look.text.muted)
        for (block in blocks) Block(block, look)
    }
}

/** The arrow at the end of a row that opens a page, as the rows of the home page have it. */
private const val ARROW_WIDTH_DP = 20
private const val ARROW_HEIGHT_DP = 28

/** The space over and under a section's name and note. */
private const val ROW_DP = 12

/** A section: its name and note, which open its page, the switch of its row on the home page, and a rule. */
@Composable
private fun Block(block: SectionBlock, look: WalletsLook) {
    val c = look.text
    val row = Modifier.kitRowTap(look.rows, look.motion.asBoolean, block.open).semantics { role = Role.Button }
    Row(row.fillMaxWidth().padding(vertical = kitPixels(ROW_DP)), verticalAlignment = KitCenterVertically) {
        Column(Modifier.weight(1f)) {
            KitLabel(appText(block.section.title), kitType(16.sp, bold = true), c.ink)
            KitLabel(appText(block.section.note), kitType(13.sp), c.muted)
        }
        KitIcon("chevron", c.ink, Modifier.size(ARROW_WIDTH_DP.dp, ARROW_HEIGHT_DP.dp))
    }
    val said = appText(R.string.section_on_home_said, appText(block.section.title))
    val whole = Modifier.fillMaxWidth().semantics { contentDescription = said }
    KitSwitch(appText(R.string.section_on_home), block.shown, c.ink, block.turn, whole)
    KitHairline(c.line)
}
