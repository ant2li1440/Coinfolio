package com.coinfolio.portfolio.ui.purchases

import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.coinfolio.portfolio.ui.kit.IconLook
import com.coinfolio.portfolio.ui.kit.KitDateBoxes
import com.coinfolio.portfolio.ui.kit.KitFieldWords
import com.coinfolio.portfolio.ui.kit.KitFormField
import com.coinfolio.portfolio.ui.kit.KitFormText
import com.coinfolio.portfolio.ui.kit.KitFormWords
import com.coinfolio.portfolio.ui.kit.KitIcon
import com.coinfolio.portfolio.ui.kit.KitIconButton
import com.coinfolio.portfolio.ui.kit.KitLinearRow
import com.coinfolio.portfolio.ui.kit.LinearShare
import com.coinfolio.portfolio.ui.kit.kitBackground
import com.coinfolio.portfolio.ui.kit.kitPixels
import java.util.function.BooleanSupplier

/* The rows of the purchase form (PurchasePage), as its LinearLayouts were. */

private const val ROW_HIGH_DP = 52
private const val ROW_SIDE_DP = 10
private const val ROW_ENDS_DP = 2
private const val ROW_GAP_DP = 6
private const val GLYPH_DP = 30
private const val LABEL_SP = 13
private const val LABEL_START_DP = 7
private const val LABEL_END_DP = 3
private const val VALUE_SP = 15
private const val LABEL_WEIGHT = 1.15f
private const val FIELD_WEIGHT = 1.3f
private const val DATE_LABEL_WEIGHT = 1f
private const val DATE_WEIGHT = 1.7f

/**
 * A row of the form as its LinearLayout was: at least 52dp high, on the [look]'s row surface 6dp under what is above
 * it, 10dp in from the sides and 2dp from the top and bottom, its children side by side as [shares] says. A tap on
 * it, but not on a field or an icon button in it, runs [tap].
 */
@Composable
internal fun FormRow(
    look: PurchasePageLook,
    tap: (() -> Unit)?,
    shares: List<LinearShare>,
    content: @Composable () -> Unit,
) {
    val latest by rememberUpdatedState(tap)
    val tapped = if (tap == null) Modifier else Modifier.pointerInput(Unit) { detectTapGestures { latest?.invoke() } }
    val row = Modifier.padding(top = kitPixels(ROW_GAP_DP)).clipToBounds().kitBackground(look.row).then(tapped)
        .padding(horizontal = kitPixels(ROW_SIDE_DP), vertical = kitPixels(ROW_ENDS_DP))
    KitLinearRow(shares, row, px(ROW_HIGH_DP) - 2 * px(ROW_ENDS_DP), content)
}

/** What gives a field the cursor by [take] and opens the keyboard for it. */
@Composable
private fun typing(take: () -> Unit): () -> Unit {
    val view = LocalView.current
    return {
        take()
        val keys = view.context.getSystemService(InputMethodManager::class.java)
        val typed = view.findFocus()
        if (keys != null && typed != null) keys.showSoftInput(typed, 0)
    }
}

/**
 * The row of the purchase's day, as a row of a field: its icon, its label and the three boxes of the date, which take
 * more of the row than a field does, and the calendar's button. A tap on the row gives the day's box the cursor.
 */
@Composable
internal fun DateRow(row: PurchaseDateRow, look: PurchasePageLook, motion: BooleanSupplier) {
    val shares = listOf(
        LinearShare.fixed(px(GLYPH_DP)),
        LinearShare.weight(DATE_LABEL_WEIGHT),
        LinearShare.weight(DATE_WEIGHT),
        LinearShare.fixed(px(ICON_DP)),
    )
    FormRow(look, typing(row.date::takeCursor), shares) {
        KitIcon(row.icon, look.accent, Modifier.size(kitPixels(GLYPH_DP)).clearAndSetSemantics { })
        Slot(Modifier.padding(start = kitPixels(LABEL_START_DP), end = kitPixels(LABEL_END_DP))) {
            KitFormWords(row.label, LABEL_SP, look.ink, false)
        }
        Slot(Modifier) { KitDateBoxes(row.date, look.date.field) }
        Icon(row.calendar, look, motion)
    }
}

/**
 * A row of a field: its icon (which a screen reader passes over), its label and its field, sharing what the icon
 * leaves as 1.15 to 1.3; its icon button, if any, after the field. A tap on the row or its label gives the
 * field the cursor after its text and opens the keyboard, as a tap on the row of Views did.
 */
@Composable
internal fun FieldRow(row: PurchaseRow, look: PurchasePageLook, motion: BooleanSupplier) {
    val edit = typing { row.state.takeCursorAtEnd() }
    val shares = listOfNotNull(
        LinearShare.fixed(px(GLYPH_DP)),
        LinearShare.weight(LABEL_WEIGHT),
        LinearShare.weight(FIELD_WEIGHT),
        row.beside?.let { LinearShare.fixed(px(ICON_DP)) },
    )
    val label = row.label.text
    val words = remember(row.hint, label) { KitFieldWords(row.hint, label) }
    FormRow(look, edit, shares) {
        KitIcon(row.icon, look.accent, Modifier.size(kitPixels(GLYPH_DP)).clearAndSetSemantics { })
        Slot(Modifier.padding(start = kitPixels(LABEL_START_DP), end = kitPixels(LABEL_END_DP))) {
            KitFormWords(label, LABEL_SP, look.ink, false)
        }
        Slot(Modifier) { KitFormField(null, row.state, words, look.field, row.keyboard) }
        row.beside?.let { Icon(it, look, motion) }
    }
}

/**
 * A row of a choice, as a row of a field: its icon, its label, what is chosen (15sp, at the end of its place, as a
 * field's value is) and the icon button that opens the list, which a tap on the row opens too.
 */
@Composable
internal fun ChoiceRow(choice: PurchaseChoice, look: PurchasePageLook, motion: BooleanSupplier) {
    val shares = listOf(
        LinearShare.fixed(px(GLYPH_DP)),
        LinearShare.weight(LABEL_WEIGHT),
        LinearShare.weight(FIELD_WEIGHT),
        LinearShare.fixed(px(ICON_DP)),
    )
    FormRow(look, { choice.choose.action.run() }, shares) {
        KitIcon(choice.icon, look.accent, Modifier.size(kitPixels(GLYPH_DP)).clearAndSetSemantics { })
        Slot(Modifier.padding(start = kitPixels(LABEL_START_DP), end = kitPixels(LABEL_END_DP))) {
            KitFormWords(choice.label, LABEL_SP, look.ink, false)
        }
        Slot(Modifier) {
            Box(contentAlignment = Alignment.CenterEnd) { KitFormText(choice.value.text, VALUE_SP, look.ink, false) }
        }
        Icon(choice.choose, look, motion)
    }
}

/** The icon button [icon] in the [look]'s accent, on its raised colour while held. */
@Composable
internal fun Icon(icon: PurchaseIcon, look: PurchasePageLook, motion: BooleanSupplier) {
    Slot(Modifier) {
        KitIconButton(IconLook(icon.name, look.accent, look.raised), icon.description, motion) { icon.action.run() }
    }
}

/** A child given all of its place, as a View is given all of its own: [content] as wide and as high as [modifier]. */
@Composable
internal fun Slot(modifier: Modifier, content: @Composable () -> Unit) = Box(modifier, propagateMinConstraints = true) {
    content()
}

/** [dp] in whole pixels, as ViewKit.dp gives it. */
@Composable
internal fun px(dp: Int): Int = with(LocalDensity.current) { kitPixels(dp).roundToPx() }
