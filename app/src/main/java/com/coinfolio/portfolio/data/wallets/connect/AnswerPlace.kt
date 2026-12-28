package com.coinfolio.portfolio.data.wallets.connect

import java.io.IOException
import org.json.JSONObject

/**
 * Where a wallet leaves its answer for this app to fetch, when it does not bring it with a link: a public server both
 * know. What fails there is an [IOException].
 */
internal interface AnswerPlace {
    /** Leaves the question [asked] there for the wallet, which then opens [back], when its link does not carry it. */
    suspend fun ask(asked: PendingConnection, back: String) = Unit

    /**
     * The wallet's answer to [asked], waited for while [wait] says so; the wallet is told at once that nothing more
     * will be asked of it.
     */
    suspend fun answer(asked: PendingConnection, wait: Waiting): WalletAnswer
}

/** Who waits for an answer: [still] says whether they do, [agreed] keeps the key of the wallet whose owner agreed. */
internal class Waiting(val still: () -> Boolean, val agreed: (String) -> Unit)

/** A TON wallet's [bridge], where it answers a question it got whole with its link. */
internal class TonPlace(private val bridge: TonBridge) : AnswerPlace {
    override suspend fun answer(asked: PendingConnection, wait: Waiting): WalletAnswer {
        val ton = TonConnect(asked.keys)
        val heard = bridge.answer(ton.box, wait.still, ton::answer)
        val said = ton.goodbye(heard.from).takeIf { heard.answer is WalletAnswer.Shown && wait.still() }
        try {
            if (said != null) bridge.send(ton.box, heard.from, said)
        } catch (_: IOException) {
            // The wallet lists the connection until its owner removes it there: it lets this app do nothing.
        }
        return heard.answer
    }
}

/** WalletConnect's [relay], where the wallets find the question too; [card] is what they show of this app. */
internal class RelayPlace(private val relay: WalletRelay, private val card: AppCard) : AnswerPlace {
    override suspend fun ask(asked: PendingConnection, back: String) {
        val question = WalletConnect(asked.keys, asked.began)
        val left = JSONObject().put("pairingTopic", question.pairing.name)
            .put("sessionProposal", question.proposal(card, back)).put("ttl", KEPT_SECONDS)
            .put("correlationId", question.id)
        relay.connected(question.side()) { ask("wc_proposeSession", left) }
    }

    override suspend fun answer(asked: PendingConnection, wait: Waiting): WalletAnswer {
        val question = WalletConnect(asked.keys, asked.began)
        return relay.connected(question.side()) {
            subscribe(question.pairing.name)
            var session = asked.peer?.let(question::session)?.also { subscribe(it.name) }
            var answer: WalletAnswer? = null
            while (answer == null) {
                val message = message()
                val told = session?.takeIf { it.name == message.topic }?.let { question.told(it, message.text) }
                val word = message.takeIf { it.topic == question.pairing.name }?.let { question.agreed(it.text) }
                if (told != null) finish(question, session!!, told)
                if (word is WalletConnect.Agreed.Yes) {
                    wait.agreed(word.theirs)
                    session = question.session(word.theirs)!!.also { subscribe(it.name) }
                }
                answer = told?.answer ?: (word as? WalletConnect.Agreed.No)?.answer
            }
            answer
        }
    }

    /** Tells the wallet that its addresses came and the connection is over; it is no matter if that is lost. */
    private suspend fun RelayTalk.finish(question: WalletConnect, session: SealedTopic, told: WalletConnect.Told) =
        try {
            publish(session.name, question.thanks(session, told), THANKS_TAG, KEPT_SECONDS)
            publish(session.name, question.goodbye(session), GOODBYE_TAG, GOODBYE_SECONDS)
        } catch (_: IOException) {
            // The wallet lists the connection until its owner removes it there: this app holds no key to it any more.
        }

    private companion object {
        /** How long the relay keeps the question and the thanks for the addresses. */
        const val KEPT_SECONDS = 300
        const val GOODBYE_SECONDS = 86_400

        /** WalletConnect's numbers of the kinds of message. */
        const val THANKS_TAG = 1_103
        const val GOODBYE_TAG = 1_112
    }
}
