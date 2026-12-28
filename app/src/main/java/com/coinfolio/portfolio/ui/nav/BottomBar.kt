package com.coinfolio.portfolio.ui.nav

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.VogueType
import com.coinfolio.portfolio.ui.kit.KitIcon
import com.coinfolio.portfolio.ui.kit.drawKitIcon
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.pressScale
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import kotlin.math.max
import kotlin.math.roundToInt

/** One place in the bar: the page it opens, its name (one of the app's texts) and its icon. */
private class Tab(val route: String, @StringRes val label: Int, val icon: String)

/** The plus in the middle adds a purchase; it is not a page. */
private const val ADD = "add"
private val TABS = listOf(
    Tab("portfolio", R.string.portfolio, "home"),
    Tab("analytics", R.string.analytics, "chart"),
    Tab(ADD, R.string.add, "add"),
    Tab("purchases", R.string.purchases, "receipt"),
    Tab("settings", R.string.settings, "settings"),
)

/** The weights of the labels: the open tab's is semibold. */
private val OPEN = FontWeight.SemiBold
private val CLOSED = FontWeight.Medium

/** The bar's surface has 16dp corners and an edge of three quarters of a whole dp. */
private const val CORNER_DP = 16
private const val EDGE_QUARTERS = 3
private const val QUARTERS = 4

/** Sizes in dp, each rounded to whole pixels as a View rounds them. */
private const val HEIGHT_DP = 66
private const val SIDES_DP = 12
private const val ABOVE_DP = 3
private const val BELOW_DP = 6
private const val INSIDE_SIDES_DP = 4
private const val INSIDE_ENDS_DP = 5
private const val ICON_WIDTH_DP = 30
private const val ICON_HEIGHT_DP = 27
private const val PLUS_DP = 48

/** What the bar shows: the palette and the open tab (null: none); nothing at all unless [visible]. */
private data class Shown(val palette: AuroraTheme.Palette, val open: String?, val visible: Boolean)

/**
 * The fixed bottom bar of the signed-in screens: four tabs and the plus that adds a purchase, drawn under the page in
 * the page's Compose view ([Content]), 66dp high, 12dp from the sides, 3dp under the page and 6dp over the screen's
 * bottom. A tab calls [goTo] with its page; the plus calls [add]. While [motion] is on, a held tab shrinks a little.
 */
class BottomBar(private val motion: BooleanSupplier, goTo: Consumer<String>, add: Runnable) {
    private var shown by mutableStateOf<Shown?>(null)
    private val tap: (String) -> Unit = { route -> if (route == ADD) add.run() else goTo.accept(route) }

    /**
     * Shows the bar in [palette] with the tab of [open] selected (none when it is not a tab), or, unless [visible],
     * takes it away: the page is then as high as the screen. Told from outside Compose: written in a snapshot of its
     * own and applied at once, as the page is (see SyncLine).
     */
    fun update(palette: AuroraTheme.Palette, open: String?, visible: Boolean) {
        Snapshot.withMutableSnapshot { shown = Shown(palette, open, visible) }
    }

    /** The bar where it is drawn, under the page: nothing before [update] or while it is taken away. */
    @Composable
    fun Content() {
        val shown = shown?.takeIf { it.visible } ?: return
        val sides = kitPixels(SIDES_DP)
        val place = Modifier
            .padding(start = sides, top = kitPixels(ABOVE_DP), end = sides, bottom = kitPixels(BELOW_DP))
            .height(kitPixels(HEIGHT_DP))
            // Clipped to its place, as its own view was: the edge of its card is smoothed just as it was.
            .clipToBounds()
            .testTag(TAG)
        Bar(shown, motion, tap, place)
    }

    companion object {
        /** The bar's own place, without the room round it, as tests find it. */
        const val TAG = "bottomNavigation"

        /** The pages the bar has a tab for. */
        @JvmStatic fun isTab(route: String?): Boolean = route != ADD && TABS.any { it.route == route }
    }
}

@Composable
private fun Bar(shown: Shown, motion: BooleanSupplier, open: (String) -> Unit, modifier: Modifier) {
    val palette = shown.palette
    val corner = kitPixels(CORNER_DP)
    val edge = edgePixels()
    Layout(
        content = { for (tab in TABS) TabItem(tab, tab.route == shown.open, palette, motion) { open(tab.route) } },
        modifier = modifier
            .drawBehind { surface(Color(palette.card), Color(palette.border), edge.toFloat(), corner.toPx()) }
            .padding(horizontal = kitPixels(INSIDE_SIDES_DP), vertical = kitPixels(INSIDE_ENDS_DP)),
        measurePolicy = EqualShares,
    )
}

/** A View edge's width in pixels: three quarters of a whole dp, at least one. */
@Composable
private fun edgePixels(): Int = max(1, LocalDensity.current.density.roundToInt() * EDGE_QUARTERS / QUARTERS)

/**
 * The bar's card drawn as a GradientDrawable draws it: the fill and the edge both on the rectangle
 * inset by half the edge, with [corner] corners.
 */
private fun DrawScope.surface(fill: Color, line: Color, edge: Float, corner: Float) {
    val inset = edge / 2f
    val box = Size(size.width - edge, size.height - edge)
    val radius = CornerRadius(minOf(corner, box.minDimension / 2f))
    drawRoundRect(fill, Offset(inset, inset), box, radius)
    drawRoundRect(line, Offset(inset, inset), box, radius, Stroke(edge))
}

/**
 * The tabs side by side in the whole height, sharing the width as LinearLayout shares it by equal
 * weights: each takes its part of what is left, rounded down, so the last ones get the spare pixels.
 */
private val EqualShares = MeasurePolicy { measurables, constraints ->
    var left = constraints.maxWidth
    var count = measurables.size
    val placeables = measurables.map {
        val share = left / count
        left -= share
        count--
        it.measure(Constraints.fixed(share, constraints.maxHeight))
    }
    layout(constraints.maxWidth, constraints.maxHeight) {
        var x = 0
        for (placeable in placeables) {
            placeable.placeRelative(x, 0)
            x += placeable.width
        }
    }
}

/** Gravity.CENTER as a LinearLayout applies it: an odd spare pixel goes below and to the right. */
private val FloorCenter = Alignment { size, space, _ ->
    IntOffset((space.width - size.width) / 2, (space.height - size.height) / 2)
}
private val FloorCenterHorizontally = Alignment.Horizontal { size, space, _ -> (space - size) / 2 }

/** One place of the bar: its icon over its name, or the round plus. */
@Composable
private fun TabItem(
    tab: Tab,
    selected: Boolean,
    palette: AuroraTheme.Palette,
    motion: BooleanSupplier,
    tap: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = pressScale(motion.asBoolean, pressed)
    val spoken = Texts.get(LocalContext.current, tab.label)
    val plus = tab.route == ADD
    val touch = if (plus) {
        Modifier.clickable(interaction, indication = null, onClick = tap)
    } else {
        Modifier.selectable(selected, interaction, indication = null, role = Role.Tab, onClick = tap)
    }
    Box(
        Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(touch)
            .semantics { contentDescription = spoken },
        contentAlignment = FloorCenter,
    ) {
        Column(horizontalAlignment = FloorCenterHorizontally) {
            if (plus) {
                Plus(palette)
            } else {
                val color = if (selected) palette.accent else palette.muted
                KitIcon(tab.icon, color, Modifier.size(kitPixels(ICON_WIDTH_DP), kitPixels(ICON_HEIGHT_DP)))
                Text(
                    spoken,
                    Modifier.fillMaxWidth().clearAndSetSemantics {},
                    Color(color),
                    textAlign = TextAlign.Center,
                    softWrap = false,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = VogueType.text(10.sp, if (selected) OPEN else CLOSED).copy(fontFeatureSettings = null),
                )
            }
        }
    }
}

/** The plus: a 48dp circle in the primary gradient, from the top left to the bottom right. */
@Composable
private fun Plus(palette: AuroraTheme.Palette) {
    val gradient = listOf(Color(palette.primaryStart), Color(palette.primaryEnd))
    Canvas(Modifier.size(kitPixels(PLUS_DP))) {
        drawOval(Brush.linearGradient(gradient, Offset.Zero, Offset(size.width, size.height)))
        drawKitIcon(ADD, palette.primaryText)
    }
}
