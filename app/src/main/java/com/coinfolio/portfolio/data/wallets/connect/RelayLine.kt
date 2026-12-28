package com.coinfolio.portfolio.data.wallets.connect

import java.io.Closeable
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.channels.Channel
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** A line to a server that carries texts both ways until it is closed; an [IOException] tells that it broke. */
interface RelayLine : Closeable {
    fun send(text: String)

    /** The next text from the server, waited for. */
    suspend fun next(): String
}

/**
 * The line to the web socket at [url]. What was sent before it is closed still goes out. A server that says more than
 * any wallet's answer takes, in one text or in many nobody read yet, is hung up on: it cannot fill the phone's memory.
 */
class SocketLine(url: String, client: OkHttpClient = shared) : RelayLine {
    private val heard = Channel<String>(MOST_UNREAD)
    private val socket = client.newWebSocket(
        Request.Builder().url(url).build(),
        object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val fits = text.length <= LONGEST
                val kept = if (fits) heard.trySend(text) else null
                // One that came after this side closed the line is no matter: the last words still go out on it.
                if (kept != null && (kept.isSuccess || kept.isClosed)) return
                heard.close(IOException("The relay said too much"))
                webSocket.cancel()
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(OVER, null)
                heard.close(IOException("The relay closed the line: $code"))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                heard.close(IOException("The line to the relay broke: ${response?.code}", t))
            }
        },
    )

    override fun send(text: String) {
        if (!socket.send(text)) throw IOException("The line to the relay is closed")
    }

    override suspend fun next(): String = heard.receive()

    override fun close() {
        socket.close(OVER, null)
        heard.cancel()
    }

    private companion object {
        /** The usual end of a web socket. */
        const val OVER = 1_000
        const val CONNECT_SECONDS = 15L

        /** Longer than any wallet's answer, and more texts than come before the app reads one. */
        const val LONGEST = 512 * 1024
        const val MOST_UNREAD = 64

        /** How often the server is asked whether it is still there; a line it does not answer on is broken. */
        const val PING_SECONDS = 20L

        val shared: OkHttpClient by lazy {
            OkHttpClient.Builder().connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
                .pingInterval(PING_SECONDS, TimeUnit.SECONDS).build()
        }
    }
}
