package com.coinfolio.portfolio.data.wallets.connect

import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletBook
import java.io.IOException
import java.net.URLEncoder
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** What the owner of [app] answered: for the connected wallet [owner], or for a new one when it is null. */
class Connected(val app: WalletApp, val owner: String?, val answer: WalletAnswer)

/**
 * What a wallet's app is told of this one: its [name], what it is ([about]), the page about it ([site]), its [icon] and
 * TON Connect's [manifest], which says the same.
 */
class AppCard(val name: String, val about: String, val site: String, val icon: String, val manifest: String)

/** Where the wallets answer: the [bridge] of a TON wallet by its address, and WalletConnect's [relay], if any. */
class WalletServers(val relay: WalletRelay?, val bridge: (String) -> TonBridge)

/**
 * Asks the apps of wallets for their owners' public addresses, one at a time: [begin] gives the link that asks, and
 * the answer comes with the link back ([answered]; Phantom, Trezor) or waits at one of the [servers] ([listen]; TON
 * Connect, WalletConnect), where [announce] leaves the question first if its link does not carry it. The connection
 * under way is kept in [store], as this app may be closed while the wallet's is open; it is over with its answer, with
 * another one begun, when it is [cancel]led, or [KEPT_MILLIS] after it began. A wallet that answered at a server is
 * told at once that nothing more will be asked of it. [card] is what the wallets show of this app.
 */
class WalletConnector(
    private val store: WalletBook.Store,
    private val card: AppCard,
    private val io: CoroutineDispatcher,
    private val clock: () -> Long = System::currentTimeMillis,
    private val servers: WalletServers,
) {
    /** The app of [wallet] that can be asked; null when there is none, or this build has no server for its answer. */
    fun app(wallet: Wallet): WalletApp? =
        WalletApp.of(wallet)?.takeIf { it.protocol !is Protocol.WalletConnect || servers.relay != null }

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

    /**
     * Leaves the question of the connection under way where the wallet looks for it, unless its link carries the
     * question itself; false when it could not.
     */
    suspend fun announce(): Boolean = try {
        withContext(io) { pending?.let { place(it.app)?.ask(it, back(it.app)) } }
        true
    } catch (_: IOException) {
        false
    }

    /** The connection under way is over, whatever comes of it. */
    fun cancel() = store.write("")

    /**
     * The answer the link [back] brought, whose parameters [parameter] reads; null when it brought none: it is no link
     * of a connection under way, or its answer waits at a server.
     */
    fun answered(back: String, parameter: (String) -> String?): Connected? {
        val asked = pending?.takeIf { back.startsWith(back(it.app)) } ?: return null
        val answer = when (asked.app.protocol) {
            Protocol.Phantom -> PhantomLink(asked.keys).answer(parameter)
            Protocol.Trezor -> TrezorLink(asked.keys).answer(parameter)
            is Protocol.Ton, is Protocol.WalletConnect -> null
        }
        return answer?.let { finished(asked, it) }
    }

    /**
     * Waits for the answer to the connection under way at its server, listening again when the server or the network
     * fails; null when it was cancelled, another one began, its time is over, or it is not answered at a server.
     */
    suspend fun listen(): Connected? {
        val asked = pending?.takeIf { it.app.protocol.remote }
        var wait = FIRST_WAIT_MILLIS
        var heard: WalletAnswer? = null
        while (heard == null && asked != null && asked.same(pending)) {
            heard = hear()
            if (heard == null) delay(wait)
            wait = minOf(wait * 2, LONGEST_WAIT_MILLIS)
        }
        return if (asked == null || heard == null || !asked.same(pending)) null else finished(asked, heard)
    }

    private fun link(asked: PendingConnection, elsewhere: Boolean): String {
        val back = back(asked.app)
        return when (val protocol = asked.app.protocol) {
            Protocol.Phantom -> PhantomLink(asked.keys).request(card.site, back)
            Protocol.Trezor -> TrezorLink(asked.keys).request(card.name, back)
            is Protocol.Ton ->
                TonConnect(asked.keys).request(protocol.link, card.manifest, back.takeUnless { elsewhere })
            is Protocol.WalletConnect -> WalletConnect(asked.keys, asked.began).uri().let {
                if (elsewhere || protocol.link == null) it else protocol.link + URLEncoder.encode(it, "UTF-8")
            }
        }
    }

    private fun finished(asked: PendingConnection, answer: WalletAnswer): Connected {
        cancel()
        return Connected(asked.app, asked.owner, answer)
    }

    /** The answer to the connection under way; null when its server failed, or nobody waits for it any more. */
    private suspend fun hear(): WalletAnswer? = withContext(io) {
        val asked = pending ?: return@withContext null
        val waiting = coroutineContext
        val wait = Waiting({ waiting.isActive && asked.same(pending) }, { !asked.same(pending) }) { theirs ->
            if (asked.same(pending)) store.write(asked.with(theirs).text())
        }
        try {
            place(asked.app)?.answer(asked, wait)
        } catch (_: IOException) {
            null
        }
    }

    /** Where [app] answers; null when it brings its answer itself. */
    private fun place(app: WalletApp): AnswerPlace? = when (val protocol = app.protocol) {
        is Protocol.Ton -> TonPlace(servers.bridge(protocol.bridge))
        is Protocol.WalletConnect -> servers.relay?.let { RelayPlace(it, card) }
        Protocol.Phantom, Protocol.Trezor -> null
    }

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
