package com.coinfolio.portfolio.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.coinfolio.portfolio.I18n
import com.coinfolio.portfolio.Texts

/**
 * A text a view model gives its screen, made with no Context at hand: one of the app's texts ([Texts]), or a text made
 * in the code. The screen says it in the language the app shows ([said]).
 */
sealed interface UiText {
    /** This text in the language [context]'s app shows. */
    fun said(context: Context): String

    /** The app's text [id], with [args] in its places (%1$s, …); an argument that is itself a [UiText] is said too. */
    data class Resource @JvmOverloads constructor(@StringRes val id: Int, val args: List<Any> = emptyList()) : UiText {
        @Suppress("SpreadOperator") // a text has a few arguments: copying them costs nothing
        override fun said(context: Context): String {
            if (args.isEmpty()) return Texts.get(context, id)
            val said = args.map { if (it is UiText) it.said(context) else it }
            return Texts.get(context, id, *said.toTypedArray())
        }
    }

    /**
     * A text made in the code: a name or a number, said as it is, or a Russian text not yet in the resources, which
     * [I18n.tr] says in English.
     */
    data class Made(val text: String) : UiText {
        override fun said(context: Context): String = I18n.tr(text) ?: text
    }
}

/** The app's text [id] in the language it shows ([Texts]), said where it is drawn. */
@Composable
fun appText(@StringRes id: Int): String = Texts.get(LocalContext.current, id)

/** The app's text [id] in the language it shows, with [args] in its places (%1$s, …), said where it is drawn. */
@Composable
fun appText(@StringRes id: Int, vararg args: Any): String = Texts.get(LocalContext.current, id, *args)
