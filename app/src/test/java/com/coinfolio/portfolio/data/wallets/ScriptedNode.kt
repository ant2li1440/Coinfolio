package com.coinfolio.portfolio.data.wallets

/**
 * A node that gives [replies] one after another, and keeps what it was asked: «GET url», or «POST url body». Asked
 * more than it was given replies for, it fails the test.
 */
internal class ScriptedNode(private vararg val replies: String) : WalletTransport {
    val asked = mutableListOf<String>()

    override fun get(url: String): String = reply("GET $url")

    override fun post(url: String, json: String): String = reply("POST $url $json")

    private fun reply(question: String): String {
        val reply = replies.getOrNull(asked.size) ?: throw AssertionError("One question too many: $question")
        asked += question
        return reply
    }
}
