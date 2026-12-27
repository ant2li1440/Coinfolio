package com.coinfolio.portfolio.ui.purchases

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Drawable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.ButtonLook
import com.coinfolio.portfolio.ui.kit.CoinfolioTheme
import com.coinfolio.portfolio.ui.kit.KitCoinSign
import com.coinfolio.portfolio.ui.kit.KitCoinSignLook
import com.coinfolio.portfolio.ui.kit.KitDate
import com.coinfolio.portfolio.ui.kit.KitFieldState
import com.coinfolio.portfolio.ui.kit.KitFormFieldLook
import com.coinfolio.portfolio.ui.kit.KitFormText
import com.coinfolio.portfolio.ui.kit.KitKeyboard
import com.coinfolio.portfolio.ui.kit.KitLineText
import com.coinfolio.portfolio.ui.kit.KitLinearColumn
import com.coinfolio.portfolio.ui.kit.KitLinearRow
import com.coinfolio.portfolio.ui.kit.KitPageButton
import com.coinfolio.portfolio.ui.kit.LinearShare
import com.coinfolio.portfolio.ui.kit.kitPixels
import java.util.function.BooleanSupplier

/*
 * The purchase form (PurchaseForm.showPurchaseFor), all of the screen it fills drawn by Compose as its column of Views
 * was: the back arrow and the heading, the coin, the rows of the date, the currency the purchase is paid in, the price,
 * the coins, what was paid and (for a purchase not in USD) the rate, the price times the coins,
 * «Подставить цену × количество», what is wrong, «Отмена» and «✓  Добавить».
 */

/**
 * The colours of the purchase form in the theme shown now (ViewKit.purchasePageLook): the [page] under it all, a row's
 * [row] surface, the [ink] of its texts, the [muted] price times the coins, what is [wrong], the [accent] of its icons
 * and the [raised] colour under a held icon and the coin's sign, the look of a row's [field] and of a [date]'s boxes,
 * and of its [button]s and its [primary] one.
 */
data class PurchasePageLook(
    val page: Int,
    val row: Drawable,
    val ink: Int,
    val muted: Int,
    val wrong: Int,
    val accent: Int,
    val raised: Int,
    val field: KitFormFieldLook,
    val date: KitFormFieldLook,
    val button: ButtonLook,
    val primary: ButtonLook,
)

/** An icon button of the form: icon [name], said as [description], running [action] on a tap. */
class PurchaseIcon(val name: String, val description: String, val action: Runnable)

/** A button of the form saying [title], running [action] on a tap. */
class PurchaseButton(val title: String, val action: Runnable)

/** The form's top: its [title] beside the back arrow ([close]), and the [coin]'s sign beside its [coinTitle]. */
class PurchaseTop(val title: String, val close: PurchaseIcon, val coin: KitCoinSignLook, val coinTitle: String)

/**
 * A row of the form under the coin: the day's ([PurchaseDateRow]), a field's ([PurchaseRow]), one on the form only at
 * times ([PurchaseShownRow]), a choice's ([PurchaseChoice]) or a line under a row ([PurchaseNote]).
 */
sealed interface PurchaseFormLine

/**
 * Whether a row is on the form now (the rate's only while the purchase is not in USD): set from outside Compose, so
 * written in a snapshot of its own and applied at once; drawn in the next frame.
 */
class PurchaseShown(shown: Boolean) {
    private var on by mutableStateOf(shown)

    /** Whether the row is shown. */
    val shown: Boolean get() = on

    /** Shows the row from now on, or hides it. */
    fun show(shown: Boolean) {
        Snapshot.withMutableSnapshot { on = shown }
    }
}

/**
 * A row of the form: its icon [icon], its [label] (which changes with the currency of the purchase), the field holding
 * [state] (showing [hint] while it is empty, called by its label by a screen reader, asking for [keyboard]) and,
 * beside the field, the icon button [beside] (the rate's) or none.
 */
class PurchaseRow(
    val icon: String,
    val label: KitLineText,
    val hint: String,
    val state: KitFieldState,
    val keyboard: KitKeyboard,
    val beside: PurchaseIcon?,
) : PurchaseFormLine

/**
 * The row of the purchase's day: its icon [icon], its [label], the three boxes of the [date] and the icon button
 * [calendar] that opens the calendar.
 */
class PurchaseDateRow(val icon: String, val label: String, val date: KitDate, val calendar: PurchaseIcon) :
    PurchaseFormLine

/** The field's [row], on the form only while [shown] says so (the rate's, while the purchase is not in USD). */
class PurchaseShownRow(val row: PurchaseRow, val shown: PurchaseShown) : PurchaseFormLine

/**
 * A line under a row saying [text] (where the rate comes from), in the muted colour of the price times the coins and
 * said to a screen reader as it changes; on the form while [shown] says so and it says something.
 */
class PurchaseNote(val text: KitLineText, val shown: PurchaseShown) : PurchaseFormLine

/**
 * A row of a choice: its icon [icon], its [label], what is chosen now ([value]) at its end and the icon button
 * [choose] beside it, which a tap on the row runs too (the list of the currencies to choose from).
 */
class PurchaseChoice(val icon: String, val label: String, val value: KitLineText, val choose: PurchaseIcon) :
    PurchaseFormLine

/**
 * What the form says under its rows: the price times the coins ([sum]), the button that has what was paid follow
 * them again ([follow]), what is wrong ([wrong], said to a screen reader as it comes); then its [cancel] and [save].
 */
class PurchaseEnd(
    val sum: KitLineText,
    val follow: PurchaseButton,
    val wrong: KitLineText,
    val cancel: PurchaseButton,
    val save: PurchaseButton,
)

/** The form's [top], its [rows] and its [end]. */
class PurchaseParts(val top: PurchaseTop, val rows: List<PurchaseFormLine>, val end: PurchaseEnd)

private const val SIDE_DP = 12
private const val TOP_DP = 6
private const val BOTTOM_DP = 8
internal const val ICON_DP = 48
private const val TITLE_SP = 21
private const val SIGN_DP = 38
private const val COIN_SP = 15
private const val COIN_START_DP = 11
private const val LINE_SP = 12
private const val NOTE_TOP_DP = 2
private const val BUTTON_ENDS_DP = 4
private const val SAVE_WEIGHT = 1.25f
private const val SAVE_GAP_DP = 8

/**
 * The form drawn by Compose ([PurchasePage]). [restyle] draws it in the colours of a theme that changed while it is
 * shown (AccountDialogs). Only made from code (PurchaseForm), so it needs no layout constructors.
 */
@SuppressLint("ViewConstructor")
class PurchasePageView(
    context: Context,
    private val parts: PurchaseParts,
    look: PurchasePageLook,
    private val motion: BooleanSupplier,
) : AbstractComposeView(context) {
    private var look by mutableStateOf(look)

    /** Draws the form in [look] from now on. */
    fun restyle(look: PurchasePageLook) {
        this.look = look
    }

    /**
     * Says that a text is typed here, as the form's column of Views held its fields: so the window lets the keyboard
     * open (a dialog asks its view whether it holds a text editor).
     */
    override fun onCheckIsTextEditor(): Boolean = true

    @Composable
    override fun Content() = CoinfolioTheme { PurchasePage(parts, look, motion) }
}

/**
 * The form on the [look]'s page colour, all of the screen, scrolling when it is higher than the screen (as a
 * ScrollView filling its window): 12dp in from the sides, 6dp from the top, 8dp from the bottom.
 */
@Composable
private fun PurchasePage(parts: PurchaseParts, look: PurchasePageLook, motion: BooleanSupplier) {
    val inset = Modifier.padding(
        start = kitPixels(SIDE_DP),
        top = kitPixels(TOP_DP),
        end = kitPixels(SIDE_DP),
        bottom = kitPixels(BOTTOM_DP),
    )
    Box(Modifier.fillMaxSize().background(Color(look.page)).verticalScroll(rememberScrollState())) {
        KitLinearColumn(inset) {
            Heading(parts.top, look, motion)
            FormRow(look, null, listOf(LinearShare.fixed(px(SIGN_DP)), LinearShare.weight(1f))) {
                // The sign in the look's colours: its disc raised, its letter in the accent (ViewKit.coinSign).
                KitCoinSign(parts.top.coin.recolored(look.raised, look.accent), SIGN_DP)
                Slot(Modifier.padding(start = kitPixels(COIN_START_DP))) {
                    KitFormText(parts.top.coinTitle, COIN_SP, look.ink, true)
                }
            }
            parts.rows.forEach { line ->
                when (line) {
                    is PurchaseDateRow -> DateRow(line, look, motion)
                    is PurchaseRow -> FieldRow(line, look, motion)
                    is PurchaseShownRow -> if (line.shown.shown) FieldRow(line.row, look, motion)
                    is PurchaseChoice -> ChoiceRow(line, look, motion)
                    is PurchaseNote -> if (line.shown.shown && line.text.text.isNotEmpty()) {
                        Slot(Modifier.padding(top = kitPixels(NOTE_TOP_DP))) {
                            val said = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                            KitFormText(line.text.text, LINE_SP, look.muted, false, said)
                        }
                    }
                }
            }
            End(parts.end, look, motion)
        }
    }
}

/** The back arrow and the heading beside it, centred on each other. */
@Composable
private fun Heading(top: PurchaseTop, look: PurchasePageLook, motion: BooleanSupplier) {
    KitLinearRow(listOf(LinearShare.fixed(px(ICON_DP)), LinearShare.weight(1f)), Modifier) {
        Icon(top.close, look, motion)
        Slot(Modifier) { KitFormText(top.title, TITLE_SP, look.ink, true) }
    }
}

/**
 * Under the rows: the price times the coins, «Подставить цену × количество» (4dp above and below), what is wrong,
 * and «Отмена» beside «✓  Добавить», which take what is left of the row as 1 to 1.25, 8dp apart.
 */
@Composable
private fun End(end: PurchaseEnd, look: PurchasePageLook, motion: BooleanSupplier) {
    Slot(Modifier) { KitFormText(end.sum.text, LINE_SP, look.muted, false) }
    Button(end.follow, look.button, motion, Modifier.padding(vertical = kitPixels(BUTTON_ENDS_DP)))
    Slot(Modifier) {
        val said = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        KitFormText(end.wrong.text, LINE_SP, look.wrong, false, said)
    }
    val shares = listOf(LinearShare.weight(1f), LinearShare.weight(SAVE_WEIGHT, px(SAVE_GAP_DP)))
    KitLinearRow(shares, Modifier) {
        Button(end.cancel, look.button, motion, Modifier)
        Button(end.save, look.primary, motion, Modifier)
    }
}

/** [button] in [look], cut at its edges as a LinearLayout cut its button; [modifier] gives its margins. */
@Composable
private fun Button(button: PurchaseButton, look: ButtonLook, motion: BooleanSupplier, modifier: Modifier) {
    Slot(modifier.clipToBounds()) {
        KitPageButton(ButtonLabel(button.title, null), look, true, motion) { button.action.run() }
    }
}
