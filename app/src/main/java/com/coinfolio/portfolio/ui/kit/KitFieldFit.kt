package com.coinfolio.portfolio.ui.kit

/**
 * How a field ([KitField]) sits in its place, as the EditText it stands for did: its type at [sp], [sideDp] in from
 * its sides and [endsDp] from its top and bottom, at least [leastDp] high.
 */
@Suppress("MagicNumber") // each size is the EditText's own, as each entry says
enum class KitFieldFit(val sp: Int, val sideDp: Int, val endsDp: Int, val leastDp: Int) {
    /**
     * A form's field (the forms' NumberField was): 18sp as the theme gives it, 12dp in from the sides, 10dp from the
     * top and bottom, at least 52dp high, on a surface of its own; what is typed at its start.
     */
    FORM(18, 12, 10, 52),

    /**
     * The value in a row of the purchase form (PurchaseForm's NumberField): 15sp as setTextSize sets it, flush with
     * the sides, 4dp from the top and bottom, at least 48dp high, on the row (no surface of its own); what is typed,
     * and the hint, at its end.
     */
    ROW(15, 0, 4, 48),

    /**
     * The words searched for in a row of a page (the coins of «Выберите монету»): as a row's value ([ROW]), but what
     * is typed, and the hint, at its start, as a text to read is.
     */
    SEARCH(15, 0, 4, 48),

    /**
     * A box of a date ([KitDateBoxes]): 16sp in the middle of a small surface of its own, 2dp in from the sides, 4dp
     * from the top and bottom, at least 44dp high.
     */
    BOX(16, 2, 4, 44),
}
