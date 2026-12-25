package com.coinfolio.portfolio

/** What the search of «Биржи и кошельки» takes for found. */
internal object Found {
    /** Whether [text] has [query] in it, letter case and the spaces round the query aside; any has an empty one. */
    @JvmStatic
    fun has(text: String, query: String): Boolean = text.contains(query.trim(), ignoreCase = true)
}
