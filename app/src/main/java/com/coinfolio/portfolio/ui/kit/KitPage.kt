@file:JvmName("KitPages")

package com.coinfolio.portfolio.ui.kit

import android.animation.TimeInterpolator
import android.graphics.Rect
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import java.util.function.BooleanSupplier
import kotlin.math.roundToInt

/** The tag of each part of a page drawn as one Compose view (Modifier.testTag), for tests to find the parts. */
const val PAGE_PART_TAG = "page.part"

/** A part of a page, drawn by Compose: what one View of the page's column was. */
interface PagePart {
    @Composable
    fun Content()
}

/**
 * A page drawn by Compose whose first part (its top row) can be revealed apart as the page comes on screen, as
 * AuroraMotion revealed the first View of a column.
 */
interface RevealsTop : Settles {
    /**
     * As the first part is laid out (at once, if it is), it fades in from [alpha] over [millis] ms, eased as [easing]
     * eases a View's animation, if it is at most [tallest] pixels high and [still] says so then. A page drawn where
     * the page before it was is laid out only as it is drawn: what it shows is not known until then.
     */
    fun reveal(tallest: Int, still: BooleanSupplier, alpha: Float, millis: Int, easing: TimeInterpolator)
}

/**
 * The first part of a page and its reveal, kept by what draws the page ([PageParts]): told from outside Compose,
 * run inside it ([Motion]).
 */
class PageTop {
    /** How high the first part is, in pixels; 0 until it is laid out. */
    private var height = 0

    /** A reveal waiting for the first part to be laid out ([reveal]), or null. */
    private var waiting: (() -> Unit)? = null

    /** How opaque the first part is: set at once when a reveal starts, so the page's first frame draws it so. */
    private val alpha = mutableFloatStateOf(1f)

    /** The last reveal asked for: the first part fades to opaque over its time, or (no easing) is at rest. */
    private val reveals = mutableStateOf(Reveal(0, 0, null))

    /**
     * As the first part is laid out (at once, if it is), it fades in from [alpha] over [millis] ms, eased as [easing]
     * eases a View's animation, if it is at most [tallest] pixels high and [still] says so then.
     */
    fun reveal(tallest: Int, still: BooleanSupplier, alpha: Float, millis: Int, easing: TimeInterpolator) {
        waiting = { if (height in 1..tallest && still.asBoolean) ask(alpha, millis, easing) }
        if (height > 0) laidOut(height)
    }

    /**
     * The first part is laid out [height] pixels high: a reveal waiting for it starts, before the part is first drawn,
     * so its first frame draws it as the reveal has it.
     */
    internal fun laidOut(height: Int) {
        this.height = height
        val reveal = waiting ?: return
        waiting = null
        reveal()
    }

    /** The first part is put at rest at once, opaque; a reveal waiting for it to be laid out does not start. */
    fun settle() {
        waiting = null
        ask(1f, 0, null)
    }

    /** Told from outside Compose: written in a snapshot of its own and applied at once (see SyncLine). */
    private fun ask(alpha: Float, millis: Int, easing: TimeInterpolator?) {
        Snapshot.withMutableSnapshot {
            this.alpha.floatValue = alpha
            reveals.value = Reveal(reveals.value.count + 1, millis, easing)
        }
    }

    /** Runs the reveal asked for last, where the page is composed. */
    @Composable
    fun Motion() {
        val reveal = reveals.value
        LaunchedEffect(reveal) {
            val easing = reveal.easing ?: return@LaunchedEffect
            val spec = tween<Float>(reveal.millis, easing = easingOf(easing))
            animate(alpha.floatValue, 1f, animationSpec = spec) { value, _ ->
                // A reveal asked for since (a settle) is not undone by a frame of this one before it is stopped.
                if (reveals.value === reveal) alpha.floatValue = value
            }
        }
    }

    /** How opaque the first part is drawn: as its reveal has it. */
    internal val opacity: Float get() = alpha.floatValue

    private class Reveal(val count: Int, val millis: Int, val easing: TimeInterpolator?)
}

/** [interpolator], which eases a View's animation, as Compose's easing: the same curve. */
internal fun easingOf(interpolator: TimeInterpolator): Easing = Easing { interpolator.getInterpolation(it) }

/**
 * A part of a page drawn over the column's margins: as wide as the page, not the column, and, first on the page, from
 * the page's top, as a View of the column with negative margins was. It keeps what it says within the margins itself.
 */
interface EdgeToEdge : PagePart

/**
 * A page's [parts] one under another with the column's [padding] round them, each measured as a View of the column
 * was: exactly as wide as the column (an [EdgeToEdge] part as wide as the page), as high as it needs. The first is
 * drawn as [top] reveals it, all its width faded alike. A [Pinned] part stays in sight as [scroll] scrolls the page
 * past it, and the parts after it are drawn where a finger has moved them sideways.
 */
@Composable
fun PageParts(
    parts: List<PagePart>,
    top: PageTop,
    padding: PaddingValues,
    modifier: Modifier = Modifier,
    scroll: ScrollState? = null,
) {
    val direction = LocalLayoutDirection.current
    val sides = Modifier.padding(
        start = padding.calculateStartPadding(direction),
        end = padding.calculateEndPadding(direction),
    )
    // A first part over the margins starts at the page's top.
    val over = parts.firstOrNull() is EdgeToEdge
    val ends = Modifier.padding(
        top = if (over) 0.dp else padding.calculateTopPadding(),
        bottom = padding.calculateBottomPadding(),
    )
    val pinned = parts.indexOfFirst { it is Pinned }
    val pin = (parts.getOrNull(pinned) as? Pinned)?.pin?.also {
        it.scroll = scroll
        it.Motion()
    }
    // Where the column is, for the part that stays in sight to tell how far down it the part is.
    val column = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Column(modifier.onPlaced { column[0] = it }.then(ends)) {
        parts.forEachIndexed { index, part ->
            // The first part is drawn as opaque as its reveal has it, telling how high it is.
            val first = if (index == 0) {
                Modifier.graphicsLayer { alpha = top.opacity }.onSizeChanged { top.laidOut(it.height) }
            } else {
                Modifier
            }
            // A View of the column was exactly as wide as the column.
            val within = if (part is EdgeToEdge) Modifier else sides
            if (pin != null && index == pinned) {
                StaysInSight(pin, column, within) { part.Content() }
                return@forEachIndexed
            }
            // What follows a part that stays in sight is drawn where a finger has moved it sideways.
            val moved = if (pin != null && index > pinned) Modifier.movedSideways(pin) else Modifier
            Box(
                Modifier.fillMaxWidth().then(first).then(moved).then(within).testTag(PAGE_PART_TAG),
                propagateMinConstraints = true,
            ) {
                part.Content()
            }
        }
    }
}

/** What [pin]'s part chooses between, drawn where a finger has moved it sideways and as faint as that makes it. */
private fun Modifier.movedSideways(pin: Pin) = graphicsLayer {
    translationX = pin.shift
    alpha = pin.opacity
}

/**
 * [pin]'s part of a page ([content], which [modifier] keeps within the column's sides): over the parts after it,
 * and, once the page is scrolled past where it is in the [column], drawn as far below its place as keeps it at the
 * page's top, on the page's colour as wide as the page, so nothing shows through it.
 */
@Composable
private fun StaysInSight(
    pin: Pin,
    column: Array<LayoutCoordinates?>,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // Where it is laid out does not change as it sinks: only where it is drawn does.
    val place = Modifier.onPlaced { box -> column[0]?.let { pin.placed(it.localPositionOf(box, Offset.Zero).y) } }
    Box(Modifier.fillMaxWidth().zIndex(1f).then(place).testTag(PAGE_PART_TAG), propagateMinConstraints = true) {
        Box(
            Modifier
                .graphicsLayer { translationY = pin.sunk }
                .drawBehind { drawRect(Color(pin.color)) }
                .then(modifier),
            propagateMinConstraints = true,
        ) {
            content()
        }
    }
}

/**
 * A page's [parts] one under another, as wide as the page, with the column's [padding] (in pixels) round them,
 * scrolled by [scroll]: what a [PageView] shows. The frame keeps [scroll] while the page stays, so a page drawn again
 * stays where it was. Each part is measured as a View of the column was ([PageParts]).
 *
 * As the page comes on screen its first part (the page's top row) can be revealed apart, as AuroraMotion revealed
 * the first View of the column: [reveal]. A page with a [Pinned] part hears a swipe sideways all over its place.
 */
class PageColumn(
    val parts: List<PagePart>,
    private val padding: Rect,
    private val scroll: ScrollState,
) : PageContent, RevealsTop {
    private val top = PageTop()

    override fun reveal(tallest: Int, still: BooleanSupplier, alpha: Float, millis: Int, easing: TimeInterpolator) =
        top.reveal(tallest, still, alpha, millis, easing)

    override fun settle() = top.settle()

    @Composable
    override fun Content() {
        top.Motion()
        val column = Modifier.fillMaxWidth().verticalScroll(scroll)
        val pin = parts.firstNotNullOfOrNull { (it as? Pinned)?.pin }
        if (pin == null) {
            PageParts(parts, top, paddingOf(padding), column)
            return
        }
        // All of the page's place (it is given the whole of it) hears a swipe sideways, under a short page too.
        Box(Modifier.swipedSideways(pin), propagateMinConstraints = true) {
            PageParts(parts, top, paddingOf(padding), column, scroll)
        }
    }
}

/** A View's [padding] (in pixels) as Compose's, to stand round what it pads as the View's did. */
@Composable
fun paddingOf(padding: Rect): PaddingValues = with(LocalDensity.current) {
    PaddingValues(padding.left.toDp(), padding.top.toDp(), padding.right.toDp(), padding.bottom.toDp())
}

/**
 * [part] [top] dp under what is over it and [bottom] dp over what is under it, as a View of the column with those
 * margins was: each margin a whole number of pixels, as ViewKit.dp rounds it.
 */
fun spaced(part: PagePart, top: Int, bottom: Int): PagePart = object : PagePart {
    @Composable
    override fun Content() {
        val margins = with(LocalDensity.current) {
            val pixels = { dp: Int -> (dp * density).roundToInt().toDp() }
            Modifier.padding(top = pixels(top), bottom = pixels(bottom))
        }
        Box(margins, propagateMinConstraints = true) { part.Content() }
    }
}

/** [part] with [padding] (in pixels) round it, as a View of the page with that padding had. */
fun padded(part: PagePart, padding: Rect): PagePart = object : PagePart {
    @Composable
    override fun Content() {
        Box(Modifier.padding(paddingOf(padding)), propagateMinConstraints = true) { part.Content() }
    }
}

/**
 * Parts shown one under another within the page, each as wide as the page's column, as a column of Views within the
 * page showed the Views put in it: what it [show]s changes without the page being drawn again.
 *
 * It is told from outside Compose, so each change is written in a snapshot of its own and applied at once (see
 * SyncLine).
 */
class ChangingParts : PagePart {
    private val shown = mutableStateOf<List<PagePart>>(emptyList())

    /** Shows [parts] from now on in place of those shown before. */
    fun show(parts: List<PagePart>) {
        Snapshot.withMutableSnapshot { shown.value = parts }
    }

    @Composable
    override fun Content() {
        Column(Modifier.fillMaxWidth()) {
            // A part shown anew is drawn anew, as a View put in the column was: nothing of the part it replaces is
            // kept (a row placed for the first time can arrive, as after a new sort).
            for (part in shown.value) {
                key(part) { Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) { part.Content() } }
            }
        }
    }
}

/**
 * [action]'s button as a part of a page, 0dp above and below (a page gives it margins with [spaced]), [cut] at its
 * edges as [KitPageAction] says.
 */
fun actionPart(action: PageAction, motion: BooleanSupplier, cut: Boolean): PagePart = object : PagePart {
    @Composable
    override fun Content() = KitPageAction(action, motion, cut = cut)
}

/** A form's field ([KitFormField]) as a part of a page: [label] above it, the field with what [state] holds. */
fun formFieldPart(
    label: String?,
    state: KitFieldState,
    words: KitFieldWords,
    look: KitFormFieldLook,
    keyboard: KitKeyboard,
): PagePart = object : PagePart {
    @Composable
    override fun Content() = KitFormField(label, state, words, look, keyboard)
}
