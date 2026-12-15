package com.coinfolio.portfolio.data

/** Statistics of use that only write down what the app told them, in turn: «keep off», «screen settings»… */
class SaidUsageStats : UsageStats {
    val said = mutableListOf<String>()

    override fun keep(on: Boolean) { said += "keep " + word(on) }

    override fun choose(on: Boolean) { said += "choose " + word(on) }

    override fun screen(name: String) { said += "screen $name" }

    override fun event(name: String, params: Map<String, String>) {
        said += (listOf(name) + params.map { (key, value) -> "$key=$value" }).joinToString(" ")
    }

    private fun word(on: Boolean) = if (on) "on" else "off"
}
