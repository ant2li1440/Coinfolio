package com.coinfolio.portfolio.ui.kit

import android.annotation.SuppressLint
import android.content.res.Resources
import android.util.TypedValue
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import kotlin.math.min

/*
 * The title of a dialog drawn by Compose (KitDialogFrame, KitDialogForm), placed, typed and fitted as the platform's
 * DialogTitle.
 */

/** The title: 18dp from the top of the dialog. */
private const val TITLE_TOP_DP = 18

/** The platform's sizes, sp: the title, and the title on two lines. */
private const val TITLE_SP = 20
private const val LONG_TITLE_SP = 18

/** The title on two lines at most when it does not fit on one, as the platform's DialogTitle does. */
private const val LONG_TITLE_LINES = 2

/**
 * How the platform's DialogTitle fits a title: on one line at 20sp ([one]); one that does not fit goes on two at 18sp
 * ([two]), cut short after them. DialogTitle decides once, at the narrowest it is laid out: a window as wide as its
 * content is first laid out at the platform's preferred dialog width ([first], pixels) when the screen is wider, so a
 * title that fits the dialog but not that width is on two lines at 18sp too. A window set across the screen is laid
 * out at its own width only ([first] is 0).
 */
internal class TitleFit(
    private val measurer: TextMeasurer,
    val one: TextStyle,
    val two: TextStyle,
    private val first: Int,
    private val screen: Int,
    private val sides: Int,
) {
    /** Whether [title] goes on two lines at 18sp in a frame whose title has [room] pixels across. */
    fun cut(title: String, room: Int): Boolean {
        val narrowest = first > 0 && first < screen
        val line = Constraints(maxWidth = if (narrowest) min(room, first - sides) else room)
        return measurer.measure(title, one, TextOverflow.Ellipsis, maxLines = 1, constraints = line).isLineEllipsized(0)
    }

    /**
     * How wide the title's place is, its sides included, in a frame at most [widest] pixels across: as a TextView
     * wraps its text, the width of its one line in its type, no wider than the room there is.
     */
    fun natural(title: String, widest: Int): Int {
        val room = (widest - sides).coerceAtLeast(0)
        val type = if (cut(title, room)) two else one
        return min(measurer.measure(title, type, maxLines = 1, softWrap = false).size.width, room) + sides
    }
}

/**
 * How a dialog's title is fitted on this screen, in the platform's type ([TitleFit]): in a window as wide as what it
 * shows ([wraps]), or in one set across the screen, as a form's on the whole screen (AccountDialogs.showForm).
 */
@Composable
internal fun rememberTitleFit(wraps: Boolean = true): TitleFit {
    val one = platformType(TITLE_SP)
    val two = platformType(LONG_TITLE_SP)
    val measurer = rememberTextMeasurer()
    val resources = LocalContext.current.resources
    val sides = 2 * with(LocalDensity.current) { kitPixels(DIALOG_SIDE_DP).roundToPx() }
    return remember(measurer, one, two, resources, sides, wraps) {
        val first = if (wraps) preferredDialogWidth(resources) else 0
        TitleFit(measurer, one, two, first, resources.displayMetrics.widthPixels, sides)
    }
}

/** The title, as [fit] fits it (TitleFit). A screen reader hears it as the dialog's heading. */
@Composable
internal fun DialogTitle(title: String, ink: Int, fit: TitleFit = rememberTitleFit()) {
    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .padding(start = kitPixels(DIALOG_SIDE_DP), end = kitPixels(DIALOG_SIDE_DP), top = kitPixels(TITLE_TOP_DP)),
    ) {
        val cut = remember(title, fit, constraints.maxWidth) { fit.cut(title, constraints.maxWidth) }
        BasicText(
            title,
            Modifier.fillMaxWidth().testTag(KIT_DIALOG_TITLE).semantics { heading() },
            (if (cut) fit.two else fit.one).copy(color = Color(ink)),
            overflow = TextOverflow.Ellipsis,
            maxLines = if (cut) LONG_TITLE_LINES else 1,
        )
    }
}

/**
 * The width (pixels) ViewRootImpl first lays out a window as wide as its content at, when the screen is wider: the
 * platform's preferred dialog width (config_prefDialogWidth), cut to whole pixels as it reads it; 0 where the platform
 * names none.
 */
@SuppressLint("DiscouragedApi") // The platform's own preference has no public name.
private fun preferredDialogWidth(resources: Resources): Int {
    val id = resources.getIdentifier("config_prefDialogWidth", "dimen", "android")
    if (id == 0) return 0
    val value = TypedValue().also { resources.getValue(id, it, true) }
    return if (value.type == TypedValue.TYPE_DIMENSION) value.getDimension(resources.displayMetrics).toInt() else 0
}
