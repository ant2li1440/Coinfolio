package com.coinfolio.portfolio.data.nft

import com.coinfolio.portfolio.data.wallets.AnswerTooLarge
import com.coinfolio.portfolio.data.wallets.WalletTransport
import java.io.IOException
import org.json.JSONObject

/** The recorded answers in `nft/`, of public wallets on 2026-12-28, cut down to a few items each. */
internal object NftSamples {
    fun text(name: String): String {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("nft/$name"))
        return stream.bufferedReader().use { it.readText() }
    }
}

/** A service that answers each JSON question as [answer] says, and keeps the questions. */
internal class AnsweringNode(private val answer: (JSONObject) -> String) : WalletTransport {
    val asked = mutableListOf<JSONObject>()

    override fun get(url: String): String = throw AssertionError("Nothing is asked so: $url")

    override fun post(url: String, json: String): String = JSONObject(json).let {
        asked += it
        answer(it)
    }

    companion object {
        fun tooLarge(): Nothing = throw AnswerTooLarge(1)

        fun silent(): Nothing = throw IOException("No answer")
    }
}
