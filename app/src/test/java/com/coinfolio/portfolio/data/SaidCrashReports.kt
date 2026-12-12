package com.coinfolio.portfolio.data

/** Crash reports that only write down what the app told them, in turn: «keep off», «choose on»… */
class SaidCrashReports : CrashReports {
    val said = mutableListOf<String>()

    override fun keep(on: Boolean) { said += "keep " + word(on) }

    override fun choose(on: Boolean) { said += "choose " + word(on) }

    private fun word(on: Boolean) = if (on) "on" else "off"
}
