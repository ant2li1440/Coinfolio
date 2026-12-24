package com.coinfolio.portfolio.ui.purchases

import android.annotation.SuppressLint
import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.CoinfolioTheme
import com.coinfolio.portfolio.ui.kit.IconLook
import com.coinfolio.portfolio.ui.kit.KitCoinSign
import com.coinfolio.portfolio.ui.kit.KitCoinSignLook
import com.coinfolio.portfolio.ui.kit.KitFieldState
import com.coinfolio.portfolio.ui.kit.KitFieldWords
import com.coinfolio.portfolio.ui.kit.KitFormField
import com.coinfolio.portfolio.ui.kit.KitFormFieldLook
import com.coinfolio.portfolio.ui.kit.KitFormText
import com.coinfolio.portfolio.ui.kit.KitIcon
import com.coinfolio.portfolio.ui.kit.KitIconButton
import com.coinfolio.portfolio.ui.kit.KitKeyboard
import com.coinfolio.portfolio.ui.kit.KitLinearRow
import com.coinfolio.portfolio.ui.kit.KitPageButton
import com.coinfolio.portfolio.ui.kit.LinearShare
import com.coinfolio.portfolio.ui.kit.kitBackground
import com.coinfolio.portfolio.ui.kit.kitPixels
import java.util.function.BooleanSupplier

/*
 * «Выберите монету» (CoinPicker.choose), all of the screen it fills drawn by Compose in the purchase form's look: the
 * back arrow and the heading, the row to search in (a magnifier and the words typed), the coins the words find, each a
 * row a tap on which chooses it, and under them, always in sight, «Добавить монету».
 */

/**
 * A coin to choose: its [sign], its [name], [symbol] and CoinGecko [id] (the words it is found by), what a screen
 * reader says of its row ([said]) and what a tap on the row does ([choose]).
 */
class CoinChoiceRow(
    val sign: KitCoinSignLook,
    val name: String,
    val symbol: String,
    val id: String,
    val said: String,
    val choose: Runnable,
)

/**
 * What the page says: its [title], what the search shows while nothing is typed ([hint]) and what stands in the
 * place of the coins when the words typed find none ([none]).
 */
class CoinChoiceWords(val title: String, val hint: String, val none: String)

/**
 * The page's parts: its [words], the back arrow ([close]), the words searched for ([query]), every coin there is to
 * choose ([coins], in the order they are listed in while nothing is typed) and «Добавить монету» ([add]); under it,
 * where what is added need not be a coin (a new purchase), «Добавить другой актив» ([other]): cash, a deposit, gold.
 */
class CoinChoiceParts @JvmOverloads constructor(
    val words: CoinChoiceWords,
    val close: PurchaseIcon,
    val query: KitFieldState,
    val coins: List<CoinChoiceRow>,
    val add: PurchaseButton,
    val other: PurchaseButton? = null,
)

/** The page's colours: the purchase form's ([page]) and the look of the words searched for ([search]). */
data class CoinChoiceLook(val page: PurchasePageLook, val search: KitFormFieldLook)

private const val EXACT = 0
private const val TICKER_START = 1
private const val NAME_START = 2
private const val ID_START = 3
private const val INSIDE = 4

/** From this many letters on, words are looked for inside a name too: one or two letters are in most names. */
private const val INSIDE_FROM = 3

/**
 * How well [term] (trimmed, in lower case, not empty) finds the coin called [name] with the ticker [symbol] and the
 * CoinGecko [id]: 0 when it is one of them, 1 when the ticker starts with it, 2 when the name or a word of it does,
 * 3 when the id does, 4 when it is only inside one of them and is three letters or more; null when it finds none.
 */
internal fun coinRank(name: String, symbol: String, id: String, term: String): Int? {
    val named = name.lowercase()
    val ticker = symbol.lowercase()
    val exact = id.lowercase()
    return when {
        term == named || term == ticker || term == exact -> EXACT
        ticker.startsWith(term) -> TICKER_START
        named.split(' ', '-', '.').any { it.startsWith(term) } -> NAME_START
        exact.startsWith(term) -> ID_START
        term.length >= INSIDE_FROM && (term in named || term in ticker || term in exact) -> INSIDE
        else -> null
    }
}

/**
 * The coins of [coins] that [query] finds, the best found first ([coinRank]) and equally found ones in the order of
 * [coins]; all of them while nothing is typed.
 */
internal fun coinsFound(coins: List<CoinChoiceRow>, query: String): List<CoinChoiceRow> {
    val term = query.trim().lowercase()
    if (term.isEmpty()) return coins
    return coins.mapNotNull { coin -> coinRank(coin.name, coin.symbol, coin.id, term)?.let { it to coin } }
        .sortedBy { it.first }.map { it.second }
}

private const val SIDE_DP = 12
private const val TOP_DP = 6
private const val BOTTOM_DP = 8
private const val ICON_DP = 48
private const val TITLE_SP = 21
private const val ROW_HIGH_DP = 52
private const val COIN_HIGH_DP = 58
private const val ROW_SIDE_DP = 10
private const val ROW_ENDS_DP = 2
private const val ROW_GAP_DP = 6
private const val GLYPH_DP = 30
private const val SEARCH_START_DP = 9
private const val SIGN_DP = 38
private const val COIN_SP = 15
private const val ID_SP = 12
private const val COIN_START_DP = 11
private const val GO_DP = 20
private const val NONE_SP = 13
private const val NONE_TOP_DP = 28
private const val NONE_SIDE_DP = 20
private const val ADD_TOP_DP = 8

/**
 * The page drawn by Compose ([CoinChoicePage]). [restyle] draws it in the colours of a theme that changed while it is
 * shown (AccountDialogs). Only made from code (CoinPicker), so it needs no layout constructors.
 */
@SuppressLint("ViewConstructor")
class CoinChoicePageView(
    context: Context,
    private val parts: CoinChoiceParts,
    look: CoinChoiceLook,
    private val motion: BooleanSupplier,
) : AbstractComposeView(context) {
    private var look by mutableStateOf(look)

    /** Draws the page in [look] from now on. */
    fun restyle(look: CoinChoiceLook) {
        this.look = look
    }

    /** Says that a text is typed here, so the window lets the keyboard open (as PurchasePageView does). */
    override fun onCheckIsTextEditor(): Boolean = true

    @Composable
    override fun Content() = CoinfolioTheme { CoinChoicePage(parts, look, motion) }
}

/**
 * The page on the [look]'s page colour, all of the screen, as far in from its edges as the purchase form: the heading
 * and the search stay at the top and «Добавить монету» at the bottom (over the keyboard while it is open), and the
 * coins found scroll between them, from their first one again each time the words change. «Добавить другой актив»,
 * when the page has it, is under «Добавить монету».
 */
@Composable
private fun CoinChoicePage(parts: CoinChoiceParts, look: CoinChoiceLook, motion: BooleanSupplier) {
    val page = look.page
    val query = parts.query.text.trim()
    val found = remember(parts.coins, query) { coinsFound(parts.coins, query) }
    val inset = Modifier.padding(
        start = kitPixels(SIDE_DP),
        top = kitPixels(TOP_DP),
        end = kitPixels(SIDE_DP),
        bottom = kitPixels(BOTTOM_DP),
    )
    Column(Modifier.fillMaxSize().background(Color(page.page)).then(inset)) {
        KitLinearRow(listOf(LinearShare.fixed(px(ICON_DP)), LinearShare.weight(1f)), Modifier) {
            Slot(Modifier) {
                val arrow = IconLook(parts.close.name, page.accent, page.raised)
                KitIconButton(arrow, parts.close.description, motion) { parts.close.action.run() }
            }
            Slot(Modifier) { KitFormText(parts.words.title, TITLE_SP, page.ink, true) }
        }
        Search(parts, look)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (found.isEmpty()) {
                None(parts.words.none, page)
            } else {
                key(query) {
                    LazyColumn(Modifier.fillMaxSize()) { items(found, key = { it.id }) { Coin(it, page) } }
                }
            }
        }
        for (button in listOfNotNull(parts.add, parts.other)) {
            Slot(Modifier.padding(top = kitPixels(ADD_TOP_DP)).clipToBounds()) {
                KitPageButton(ButtonLabel(button.title, null), page.button, true, motion) { button.action.run() }
            }
        }
    }
}

/**
 * The row to search in, as a row of the purchase form: the magnifier (which a screen reader passes over) and the
 * words typed, from the start of the row. A tap anywhere on it gives the field the cursor and opens the keyboard.
 */
@Composable
private fun Search(parts: CoinChoiceParts, look: CoinChoiceLook) {
    val view = LocalView.current
    val words = remember(parts.words.hint) { KitFieldWords(parts.words.hint, parts.words.hint) }
    val row = Modifier.padding(top = kitPixels(ROW_GAP_DP)).clipToBounds().kitBackground(look.page.row)
        .pointerInput(Unit) {
            detectTapGestures {
                parts.query.takeCursorAtEnd()
                val keys = view.context.getSystemService(InputMethodManager::class.java)
                val typing = view.findFocus()
                if (keys != null && typing != null) keys.showSoftInput(typing, 0)
            }
        }
        .padding(horizontal = kitPixels(ROW_SIDE_DP), vertical = kitPixels(ROW_ENDS_DP))
    val shares = listOf(LinearShare.fixed(px(GLYPH_DP)), LinearShare.weight(1f, px(SEARCH_START_DP)))
    KitLinearRow(shares, row, px(ROW_HIGH_DP) - 2 * px(ROW_ENDS_DP)) {
        KitIcon("search", look.page.accent, Modifier.size(kitPixels(GLYPH_DP)).clearAndSetSemantics { })
        Slot(Modifier) { KitFormField(null, parts.query, words, look.search, KitKeyboard.TEXT) }
    }
}

/**
 * A coin to choose, a row as the purchase form's coin is: its sign in the look's colours, its name and ticker with
 * its CoinGecko id under them, and an arrow at its end. A tap on the row chooses the coin; a screen reader says the
 * row as one ([CoinChoiceRow.said]) and passes over its parts, the sign's logo too: said after the row, the logo
 * («Логотип Bitcoin») would only repeat the coin's name.
 */
@Composable
private fun Coin(coin: CoinChoiceRow, look: PurchasePageLook) {
    val row = Modifier.padding(top = kitPixels(ROW_GAP_DP)).clipToBounds().kitBackground(look.row)
        .clickable(remember { MutableInteractionSource() }, indication = null) { coin.choose.run() }
        .semantics { contentDescription = coin.said }
        .padding(horizontal = kitPixels(ROW_SIDE_DP), vertical = kitPixels(ROW_ENDS_DP))
    val shares = listOf(
        LinearShare.fixed(px(SIGN_DP)),
        LinearShare.weight(1f, px(COIN_START_DP)),
        LinearShare.fixed(px(GO_DP)),
    )
    KitLinearRow(shares, row, px(COIN_HIGH_DP) - 2 * px(ROW_ENDS_DP)) {
        Slot(Modifier.clearAndSetSemantics { }) { KitCoinSign(coin.sign.recolored(look.raised, look.accent), SIGN_DP) }
        Column(Modifier.clearAndSetSemantics { }) {
            KitFormText(coin.name + " · " + coin.symbol, COIN_SP, look.ink, true)
            KitFormText("ID: " + coin.id, ID_SP, look.muted, false)
        }
        KitIcon("chevron", look.muted, Modifier.size(kitPixels(GO_DP)).clearAndSetSemantics { })
    }
}

/** What stands in the place of the coins when none is found: [text], muted, in the middle, said as it comes. */
@Composable
private fun None(text: String, look: PurchasePageLook) {
    val place = Modifier.fillMaxWidth().padding(top = kitPixels(NONE_TOP_DP))
        .padding(horizontal = kitPixels(NONE_SIDE_DP))
    Box(place, contentAlignment = Alignment.TopCenter) {
        val said = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        KitFormText(text, NONE_SP, look.muted, false, said)
    }
}

/** A child given all of its place, as a View is given all of its own: [content] as wide and as high as [modifier]. */
@Composable
private fun Slot(modifier: Modifier, content: @Composable () -> Unit) = Box(modifier, propagateMinConstraints = true) {
    content()
}

/** [dp] in whole pixels, as ViewKit.dp gives it. */
@Composable
private fun px(dp: Int): Int = with(LocalDensity.current) { kitPixels(dp).roundToPx() }
