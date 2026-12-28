package com.coinfolio.portfolio.data.wallets.connect

import java.io.IOException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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

/**
 * Who waits for an answer: [still] says whether they do, [over] whether nobody will wait for it again, and [agreed]
 * keeps the key of the wallet whose owner agreed.
 */
internal class Waiting(val still: () -> Boolean, val over: () -> Boolean, val agreed: (String) -> Unit)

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
            when (val word = asked.peer?.let { WalletConnect.Agreed.Yes(it) } ?: word(question, wait)) {
                is WalletConnect.Agreed.Yes -> addresses(question, word.theirs, wait)
                is WalletConnect.Agreed.No -> word.answer
            }
        }
    }

    /**
     * The word of the wallet's owner, waited for. The first wallet that answers is the only one listened to: whoever
     * sees the question's code later cannot put another in its place.
     */
    private suspend fun RelayTalk.word(question: WalletConnect, wait: Waiting): WalletConnect.Agreed {
        var word: WalletConnect.Agreed? = null
        while (word == null) {
            word = message().takeIf { it.topic == question.pairing.name }?.let { question.agreed(it.text) }
        }
        if (word is WalletConnect.Agreed.Yes) wait.agreed(word.theirs)
        return word
    }

    /**
     * The addresses of the wallet whose key is [theirs], waited for. The wallet is told that the connection is over
     * when they came, and also when nobody waits for them any more.
     */
    private suspend fun RelayTalk.addresses(question: WalletConnect, theirs: String, wait: Waiting): WalletAnswer {
        val session = question.session(theirs) ?: throw IOException("The wallet's key is none")
        var told: WalletConnect.Told? = null
        try {
            subscribe(session.name)
            while (told == null) {
                told = message().takeIf { it.topic == session.name }?.let { question.told(session, theirs, it.text) }
            }
            lost { publish(session.name, question.thanks(session, told), THANKS_TAG, KEPT_SECONDS) }
            return told.answer
        } finally {
            if (told != null || wait.over()) {
                withContext(NonCancellable) {
                    withTimeoutOrNull(GOODBYE_MILLIS) {
                        lost { publish(session.name, question.goodbye(session), GOODBYE_TAG, GOODBYE_SECONDS) }
                    }
                }
            }
        }
    }

    /** It is no matter if what [say] tells the wallet is lost: it lists the connection until its owner removes it. */
    private suspend fun lost(say: suspend () -> Unit) = try {
        say()
    } catch (_: IOException) {
        // This app holds no key to the connection any more.
    }

    private companion object {
        /** How long the relay keeps the question and the thanks for the addresses. */
        const val KEPT_SECONDS = 300
        const val GOODBYE_SECONDS = 86_400

        /** How long the wallet is told that nobody waits for it any more. */
        const val GOODBYE_MILLIS = 5_000L

        /** WalletConnect's numbers of the kinds of message. */
        const val THANKS_TAG = 1_103
        const val GOODBYE_TAG = 1_112
    }
}
