package com.coinfolio.portfolio.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.semantics.clearAndSetSemantics

/** What a page shows, drawn by Compose where the page is: a column of parts, a list of rows, the purchases. */
interface PageContent {
    /** The page, as large as the place it is given: it scrolls by itself. */
    @Composable
    fun Content()
}

/**
 * A page on screen: one Compose view drawing what the page shows ([content]), all of the page, which scrolls by
 * itself. With a [pull] the page is pulled down from its top to refresh the prices: a spinner comes down with it, and
 * a pull far enough runs [Pull.refresh] as the finger lifts; the spinner goes back at once. A pull on a page scrolled
 * down scrolls the page back first.
 *
 * It is composed when first measured, not when put on screen: by then the page has been given what it shows, and its
 * first frame has it.
 */
@SuppressLint("ViewConstructor")
class PageView(context: Context, private val pull: Pull?) : AbstractComposeView(context) {
    /** The pull that refreshes prices: its spinner in [color] on a circle of [circle], and what a pull runs. */
    class Pull(val color: Int, val circle: Int, val refresh: Runnable)

    private val shown = mutableStateOf<PageContent?>(null)

    /**
     * What the page shows; null before it is given any. Told from outside Compose, so it is written in a snapshot of
     * its own and applied at once (see SyncLine).
     */
    var content: PageContent?
        get() = shown.value
        set(value) {
            Snapshot.withMutableSnapshot { shown.value = value }
        }

    /** The page can be pulled to refresh prices. */
    val pulls: Boolean get() = pull != null

    override val shouldCreateCompositionOnAttachedToWindow: Boolean get() = false

    @Composable
    override fun Content() {
        val page = shown.value ?: return
        val pull = pull
        if (pull == null) Whole { page.Content() } else Pulled(pull) { page.Content() }
    }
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
private fun Pulled(pull: PageView.Pull, content: @Composable () -> Unit) {
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        // The spinner goes back as soon as the finger lifts, as it always did: the refresh is not waited for here.
        isRefreshing = false,
        onRefresh = { pull.refresh.run() },
        modifier = Modifier.fillMaxSize(),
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
