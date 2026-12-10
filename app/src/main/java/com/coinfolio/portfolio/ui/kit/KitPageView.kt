package com.coinfolio.portfolio.ui.kit

import android.animation.TimeInterpolator
import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.coinfolio.portfolio.ui.nav.PageNav
import com.coinfolio.portfolio.ui.nav.PageRoute

/** What a page shows, drawn by Compose where the page is: a column of parts, a list of rows, the purchases. */
interface PageContent {
    /** The page, as large as the place it is given: it scrolls by itself. */
    @Composable
    fun Content()
}

/**
 * The page on screen: one Compose view drawing what the page shows ([content]), all of the page, which scrolls by
 * itself; it shows one page after another, each drawn afresh, as the destination of the pages' navigation graph
 * ([PageNav]) at the page's route ([show]). With a [pull] the page is pulled down from its top to
 * refresh the prices: a spinner comes down with it, and a pull far enough runs [Pull.refresh] as the finger lifts; the
 * spinner goes back at once. A pull on a page scrolled down scrolls the page back first.
 *
 * It is composed when first measured, not when put on screen: by then the page has been given what it shows, and its
 * first frame has it. As a page comes on screen it slides into its place as [slide] moves it.
 */
@SuppressLint("ViewConstructor")
class PageView(context: Context, pull: Pull? = null) : AbstractComposeView(context) {
    /** The pull that refreshes prices: its spinner in [color] on a circle of [circle], and what a pull runs. */
    class Pull(val color: Int, val circle: Int, val refresh: Runnable)

    private val pulled = mutableStateOf(pull)

    /** The pages' navigation graph: the page shown is its destination at the page's route. */
    val nav = PageNav(context)

    /** What the page shows; null before it is given any. Given here, it is shown at the route shown now ([show]). */
    var content: PageContent?
        get() = nav.page
        set(value) = show(nav.route, value)

    /** Shows [page] (none: nothing) at [route]: the graph goes there at once, as a page of [PageRoute] it is. */
    fun show(route: String, page: PageContent?) = nav.show(route, page)

    /**
     * The pull that refreshes prices on the page shown, or null: the page is not pulled. Told from outside Compose,
     * as [content] is.
     */
    var pull: Pull?
        get() = pulled.value
        set(value) {
            Snapshot.withMutableSnapshot { pulled.value = value }
        }

    /** The page can be pulled to refresh prices. */
    val pulls: Boolean get() = pull != null

    /** How the page slides into its place as it comes on screen. */
    val slide = PageSlide()

    override val shouldCreateCompositionOnAttachedToWindow: Boolean get() = false

    @Composable
    override fun Content() {
        if (nav.page == null) return
        val pull = pulled.value
        slide.Motion()
        // All of the page moves, as the page's View did: read as it is drawn, so a slide draws again, not composes.
        val slid = Modifier.graphicsLayer { translationY = slide.offsetPx }
        // The graph draws the page shown: its destination at the page's route.
        val drawn: @Composable () -> Unit = { nav.Host() }
        if (pull == null) Whole(slid, drawn) else Pulled(pull, slid, drawn)
    }
}

/**
 * How a page slides into its place as it comes on screen: drawn away from its place at once, then moved back to it.
 * Told from outside Compose, run where the page is composed ([Motion]), as [PageTop] is.
 */
class PageSlide : Settles {
    /** How far below its place the page is drawn, in pixels (above, if negative): set at once when a slide starts. */
    private val offset = mutableFloatStateOf(0f)

    /** The last slide asked for: the page moves back to its place over its time, or (no easing) is in it. */
    private val slides = mutableStateOf(Slide(0, 0, null))

    /** The page is drawn [fromPx] pixels below its place (above, if negative) and slides back over [millis] ms. */
    fun slide(fromPx: Float, millis: Int, easing: TimeInterpolator) = ask(fromPx, millis, easing)

    /** The page is put in its place at once. */
    override fun settle() = ask(0f, 0, null)

    /** How far below its place the page is drawn now, in pixels; 0 in its place. */
    val offsetPx: Float get() = offset.floatValue

    /** The page is not yet in its place. */
    val moving: Boolean get() = offset.floatValue != 0f

    /** Told from outside Compose: written in a snapshot of its own and applied at once (see SyncLine). */
    private fun ask(fromPx: Float, millis: Int, easing: TimeInterpolator?) {
        Snapshot.withMutableSnapshot {
            offset.floatValue = fromPx
            slides.value = Slide(slides.value.count + 1, millis, easing)
        }
    }

    /** Runs the slide asked for last, where the page is composed. */
    @Composable
    fun Motion() {
        val slide = slides.value
        LaunchedEffect(slide) {
            val easing = slide.easing ?: return@LaunchedEffect
            val spec = tween<Float>(slide.millis, easing = easingOf(easing))
            animate(offset.floatValue, 0f, animationSpec = spec) { value, _ ->
                // A slide asked for since (a settle) is not undone by a frame of this one before it is stopped.
                if (slides.value === slide) offset.floatValue = value
            }
        }
    }

    private class Slide(val count: Int, val millis: Int, val easing: TimeInterpolator?)
}

/**
 * [content] given the place the page is given, as a View in the page's place was: all of the frame's page, or, where
 * the page is as high as what it shows (in a test), as high as that.
 */
@Composable
private fun Whole(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier, propagateMinConstraints = true) { content() }
}

/** [content] all of the page, pulled down from its top as [pull] says. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Pulled(pull: PageView.Pull, modifier: Modifier, content: @Composable () -> Unit) {
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        // The spinner goes back as soon as the finger lifts, as it always did: the refresh is not waited for here.
        isRefreshing = false,
        onRefresh = { pull.refresh.run() },
        modifier = modifier.fillMaxSize(),
        state = state,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = state,
                isRefreshing = false,
                // Not a part of the page a screen reader meets, as the spinner over the page's Views was not.
                modifier = Modifier.align(Alignment.TopCenter).clearAndSetSemantics { },
                containerColor = Color(pull.circle),
                color = Color(pull.color),
            )
        },
    ) {
        // The pull's box lets what is in it be smaller than it: the page is all of it all the same.
        Whole(Modifier.fillMaxSize(), content)
    }
}
