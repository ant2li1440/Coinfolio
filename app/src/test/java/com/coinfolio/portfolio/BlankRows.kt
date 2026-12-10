package com.coinfolio.portfolio

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.ui.kit.DrawnRow
import com.coinfolio.portfolio.ui.kit.PagePart
import java.util.function.IntFunction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Rows a list draws, for tests: blank, [heightDp] tall, each tagged [TAG] so it is found on screen, and known by its
 * place among the rows (its key).
 */
object BlankRows {
    const val TAG = "blank-row"

    @JvmStatic
    fun of(heightDp: Int): IntFunction<DrawnRow> = rows(heightDp, Modifier)

    /** As [of], with rows that can take focus, as a coin row can. */
    @JvmStatic
    fun focusable(heightDp: Int): IntFunction<DrawnRow> = rows(heightDp, Modifier.focusable())

    private fun rows(heightDp: Int, more: Modifier) = IntFunction<DrawnRow> { index ->
        object : DrawnRow {
            override val key: Any = index

            @Composable
            override fun Content() = Box(Modifier.fillMaxWidth().height(heightDp.dp).testTag(TAG).then(more))
        }
    }
}

/** A part of a page, for tests: blank, [heightDp] tall, tagged [tag] so it is found on screen. */
class BlankPart(private val heightDp: Int, private val tag: String) : PagePart {
    @Composable
    override fun Content() = Box(Modifier.fillMaxWidth().height(heightDp.dp).testTag(tag))
}

/**
 * A blank part of a page, [heightDp] tall and tagged [tag], that can ask to be seen ([ask]), as a field taking the
 * cursor does.
 */
@OptIn(ExperimentalFoundationApi::class)
class AskingPart(private val heightDp: Int, private val tag: String) : PagePart {
    private val requester = BringIntoViewRequester()
    private var scope: CoroutineScope? = null

    @Composable
    override fun Content() {
        scope = rememberCoroutineScope()
        Box(Modifier.fillMaxWidth().height(heightDp.dp).bringIntoViewRequester(requester).testTag(tag))
    }

    /** Asks whatever scrolls it to bring it whole on screen. */
    fun ask() {
        scope!!.launch { requester.bringIntoView() }
    }
}
