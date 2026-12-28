package com.coinfolio.portfolio.data.wallets.connect

import com.coinfolio.portfolio.data.wallets.WalletBook
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** What the owner of [app] answered: for the connected wallet [owner], or for a new one when it is null. */
class Connected(val app: WalletApp, val owner: String?, val answer: WalletAnswer)

/** What a wallet's app is told of this one: its [name], the page about it ([site]) and TON Connect's [manifest]. */
class AppCard(val name: String, val site: String, val manifest: String)

/**
 * Asks the apps of wallets for their owners' public addresses, one at a time: [begin] gives the link that asks, and
 * the answer comes with the link back ([answered]; Phantom, Trezor) or over a bridge ([listen]; TON Connect). The
 * connection under way is kept in [store], as this app may be closed while the wallet's is open; it is over with its
 * answer, with another one begun, when it is [cancel]led, or [KEPT_MILLIS] after it began. A wallet that answered over
 * a bridge is told at once that nothing more will be asked of it. [card] is what the wallets show of this app.
 */
class WalletConnector(
    private val store: WalletBook.Store,
    private val card: AppCard,
    private val io: CoroutineDispatcher,
    private val clock: () -> Long = System::currentTimeMillis,
    private val bridge: (String) -> TonBridge,
) {
    /** The connection asked for and not answered yet; null when there is none, or its time is over. */
    val pending: PendingConnection?
        get() = PendingConnection.of(store.read())?.takeIf { clock() - it.began in 0..KEPT_MILLIS }

    /**
     * The link that asks the owner of [app] for an address of the connected wallet [owner], or of a new one (null);
     * the wallet comes back to this app once answered, or stays as it is on another phone ([elsewhere]).
     */
    fun begin(app: WalletApp, owner: String?, elsewhere: Boolean = false): String {
        val asked = PendingConnection(app, ConnectionKeys.fresh(), owner, clock())
        store.write(asked.text())
        return link(asked, elsewhere)
    }

    /** The connection under way is over, whatever comes of it. */
    fun cancel() = store.write("")

    /**
     * The answer the link [back] brought, whose parameters [parameter] reads; null when it brought none: it is no link
     * of a connection under way, or its answer comes over a bridge.
     */
    fun answered(back: String, parameter: (String) -> String?): Connected? {
        val asked = pending?.takeIf { back.startsWith(back(it.app)) } ?: return null
        val answer = when (asked.app.protocol) {
            Protocol.Phantom -> PhantomLink(asked.keys).answer(parameter)
            Protocol.Trezor -> TrezorLink(asked.keys).answer(parameter)
            is Protocol.Ton -> null
        }
        return answer?.let { finished(asked, it) }
    }

    /**
     * Waits for the answer to the connection under way at its bridge, listening again when the bridge or the network
     * fails; null when it was cancelled, another one began, its time is over, or it is not answered at a bridge.
     */
    suspend fun listen(): Connected? {
        val asked = pending?.takeIf { it.app.protocol is Protocol.Ton }
        var wait = FIRST_WAIT_MILLIS
        var heard: TonBridge.Answered? = null
        while (heard == null && asked != null && isStill(asked)) {
            heard = hear(asked)
            if (heard == null) delay(wait)
            wait = minOf(wait * 2, LONGEST_WAIT_MILLIS)
        }
        if (asked == null || heard == null || !isStill(asked)) return null
        goodbye(asked, heard)
        return finished(asked, heard.answer)
    }

    private fun link(asked: PendingConnection, elsewhere: Boolean): String {
        val back = back(asked.app)
        return when (val protocol = asked.app.protocol) {
            Protocol.Phantom -> PhantomLink(asked.keys).request(card.site, back)
            Protocol.Trezor -> TrezorLink(asked.keys).request(card.name, back)
            is Protocol.Ton ->
                TonConnect(asked.keys).request(protocol.link, card.manifest, back.takeUnless { elsewhere })
        }
    }

    private fun isStill(asked: PendingConnection): Boolean = pending?.text() == asked.text()

    private fun finished(asked: PendingConnection, answer: WalletAnswer): Connected {
        cancel()
        return Connected(asked.app, asked.owner, answer)
    }

    /** The wallet's answer at the bridge of [asked]; null when the bridge failed, or nobody waits for it any more. */
    private suspend fun hear(asked: PendingConnection): TonBridge.Answered? = withContext(io) {
        val ton = TonConnect(asked.keys)
        val waiting = coroutineContext
        try {
            bridgeOf(asked).answer(ton.box, { waiting.isActive && isStill(asked) }, ton::answer)
        } catch (_: IOException) {
            null
        }
    }

    /** Tells the wallet that the connection is over; it is no matter if that is lost. */
    private suspend fun goodbye(asked: PendingConnection, heard: TonBridge.Answered) = withContext(io) {
        val ton = TonConnect(asked.keys)
        val said = ton.goodbye(heard.from).takeIf { heard.answer is WalletAnswer.Shown }
        try {
            if (said != null) bridgeOf(asked).send(ton.box, heard.from, said)
        } catch (_: IOException) {
            // The wallet lists the connection until its owner removes it there: it lets this app do nothing.
        }
    }

    private fun bridgeOf(asked: PendingConnection) = bridge((asked.app.protocol as Protocol.Ton).bridge)

    companion object {
        /** The scheme of the links that lead back to this app from a wallet's (AndroidManifest.xml). */
        const val SCHEME = "coinfolio"

        /** How long an answer is waited for: the bridges keep one for less. */
        const val KEPT_MILLIS = 10 * 60_000L
        private const val FIRST_WAIT_MILLIS = 1_000L
        private const val LONGEST_WAIT_MILLIS = 15_000L

        private fun back(app: WalletApp) = "$SCHEME://wallet/${app.wallet.id}"
    }
}
