package com.coinfolio.portfolio.domain

/**
 * The texts that code without an Android Context gives the user — the reason a record is refused, an error of a
 * calculation — in the language the app shows. The app tells it where its texts are ([use]: CoinfolioApplication
 * hands it [com.coinfolio.portfolio.Texts]) before any screen, widget or worker runs.
 */
object UserTexts {
    /** Where the texts come from: the text of a string resource [id] with [args] in its places. */
    fun interface Source {
        fun text(id: Int, args: Array<out Any>): String
    }

    @Volatile private var source: Source? = null

    @JvmStatic fun use(texts: Source) {
        source = texts
    }

    /**
     * The text of the string resource [id] with [args] in its places. Without the app's texts — code run on a plain
     * JVM, as a unit test without Robolectric — the resource's number, so the text is never empty.
     */
    @JvmStatic fun get(id: Int, vararg args: Any): String = source?.text(id, args) ?: "#$id"
}
