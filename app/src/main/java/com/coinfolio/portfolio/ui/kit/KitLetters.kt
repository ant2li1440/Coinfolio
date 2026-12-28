package com.coinfolio.portfolio.ui.kit

import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.Texts
import java.util.Locale

/**
 * A name of a coin or of networks in capitals: a word of Latin letters is written the same in every language
 * («BITCOIN», not the Turkish «BİTCOİN»), any other as the app's language writes it.
 */
fun nameCapitals(name: String): String = name.split(' ').joinToString(" ") { word ->
    word.uppercase(if (word.all { it.code < ASCII_END }) Locale.ROOT else Texts.locale())
}

/** The first letter past those of ASCII, in which the names of coins and networks are written. */
private const val ASCII_END = 128

/** [space] between the letters, or none in a language whose letters are joined ([Language.joined]). */
fun spaced(space: TextUnit): TextUnit = if (AppLanguage.current.joined) 0.em else space
