package com.coinfolio.portfolio.ui.insights

import com.coinfolio.portfolio.Formats

/** A plus or a minus before a currency sign, as in «+$4,872.64». */
private val SIGN_BEFORE_SYMBOL = Regex("([+${Formats.MINUS}])(?=\\p{Sc})")

/**
 * [text] with each plus or minus before a currency sign joined to it by a word joiner, which is not seen: a line breaks
 * between them otherwise (with the system's type much larger, «+ / $4,872.64» reads as two amounts).
 */
internal fun joinSigns(text: String) = text.replace(SIGN_BEFORE_SYMBOL, "$1\u2060")
