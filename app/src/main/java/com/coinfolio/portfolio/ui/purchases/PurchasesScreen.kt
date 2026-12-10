package com.coinfolio.portfolio.ui.purchases

import android.animation.TimeInterpolator
import android.content.Context
import android.graphics.Rect
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.I18n
import com.coinfolio.portfolio.VogueType
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.PageParts
import com.coinfolio.portfolio.ui.kit.PageTop
import com.coinfolio.portfolio.ui.kit.RevealsTop
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.paddingOf
import java.util.function.BooleanSupplier

/** Colours of the table; the activity passes its current palette. */
data class PurchasesColors(val text: Int, val muted: Int, val line: Int, val pressed: Int, val page: Int) {
    companion object {
        /** Same colours the View table used (Appearance.updatePalette). */
        @JvmStatic fun from(p: AuroraTheme.Palette) = PurchasesColors(
            text = p.text, muted = if (p.dark) p.muted else 0xff5f6880.toInt(), line = p.border,
            pressed = p.raised, page = p.background,
        )
    }
}

/**
 * The purchases page, drawn by Compose: a lazy list whose first item is the page's parts (its heading and the table
 * above the rows, with the column's padding round them), then the rows and, after a short table, the button to add
 * one. As the page comes on screen its heading can be revealed apart ([RevealsTop]). One instance per activity.
 */
class PurchasesHost(context: Context, private val model: PurchasesViewModel,
                    private val open: (Portfolio.Purchase) -> Unit) : RevealsTop {
    private val header = mutableStateOf<List<PagePart>>(emptyList())
    private val headerPadding = mutableStateOf(Rect())

    /** The heading, the first of the page's parts, and its reveal. */
    private val pageTop = PageTop()
    private val bottom = mutableStateOf<PageAction?>(null)
    private var motion = BooleanSupplier { false }
    private val colors = mutableStateOf<PurchasesColors?>(null)
    private val list = model.listPosition.let { LazyListState(it[0], it[1]) }

    val view: ComposeView = ComposeView(context).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            pageTop.Motion()
            val state by model.state.collectAsStateWithLifecycle()
            colors.value?.let { Page(state, it) }
        }
    }

    override val firstHeight: Int get() = pageTop.height

    override fun reveal(alpha: Float, millis: Int, easing: TimeInterpolator) = pageTop.reveal(alpha, millis, easing)

    override fun settle() = pageTop.settle()

    /**
     * Fills the page with [header] (its parts, with [padding] in pixels round them, as the column had) on top and
     * the button [add] after the rows (null when the button is in the header or the ledger is still loading);
     * [motion] (the app's motion) shrinks it while held. The rows and the button stand [SIDE_DP] from the sides.
     */
    fun attach(header: List<PagePart>, padding: Rect, add: PageAction?, palette: AuroraTheme.Palette,
               motion: BooleanSupplier) {
        colors.value = PurchasesColors.from(palette)
        this.header.value = header.toList()
        headerPadding.value = Rect(padding)
        this.motion = motion
        bottom.value = add
    }

    /** Back to the first row, as after switching accounts. */
    fun reset() {
        model.listPosition = intArrayOf(0, 0)
        list.requestScrollToItem(0)
    }

    @Composable
    private fun Page(state: PurchasesUiState, c: PurchasesColors) {
        LaunchedEffect(list) {
            snapshotFlow { intArrayOf(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset) }
                .collect { model.listPosition = it }
        }
        LazyColumn(Modifier.fillMaxSize().background(Color(c.page)).testTag("purchases.list"), state = list,
            contentPadding = PaddingValues(bottom = 8.dp)) {
            item(key = "header") {
                PageParts(header.value, pageTop, Modifier.fillMaxWidth().padding(paddingOf(headerPadding.value)))
            }
            items(state.lines, key = { it.purchase.id }) { line ->
                Line(line, c, Modifier.padding(horizontal = SIDE_DP.dp)) { open(line.purchase) }
            }
            bottom.value?.let { add ->
                item(key = "add") {
                    // 4dp above and below, as the button's View had.
                    KitPageAction(add, motion, Modifier.padding(horizontal = SIDE_DP.dp)
                        .padding(vertical = kitPixels(BUTTON_MARGIN_DP)))
                }
            }
        }
    }
}

/** Space between the sides of the page and the rows or the button under them (dp). */
private const val SIDE_DP = 12

/** Space above and below the button to add a purchase (dp). */
private const val BUTTON_MARGIN_DP = 4

/** One purchase: coin and date, then price, quantity and invested, aligned right. */
@Composable
fun Line(line: PurchaseLine, c: PurchasesColors, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val description = I18n.tr(line.description)!!
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .background(if (pressed) Color(c.pressed) else Color.Transparent, RoundedCornerShape(16.dp))
                .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
                .clearAndSetSemantics {
                    contentDescription = description
                    role = Role.Button
                    testTag = "purchase." + line.purchase.id
                    onClick { onClick(); true }
                }
                .padding(horizontal = 4.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1.1f).padding(horizontal = 2.dp, vertical = 6.dp)) {
                Text(line.symbol, style = VogueType.text(14.sp, FontWeight.SemiBold), color = Color(c.text))
                Text(line.date, style = VogueType.text(12.sp), color = Color(c.muted))
            }
            Cell(line.price, c)
            Cell(line.quantity, c)
            Cell(line.invested, c)
        }
        Box(Modifier.fillMaxWidth().height(0.75.dp).background(Color(c.line)))
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Cell(value: String, c: PurchasesColors) {
    Text(value, style = VogueType.text(13.sp), color = Color(c.text), textAlign = TextAlign.End,
        modifier = Modifier.weight(1f).padding(horizontal = 2.dp, vertical = 6.dp))
}
