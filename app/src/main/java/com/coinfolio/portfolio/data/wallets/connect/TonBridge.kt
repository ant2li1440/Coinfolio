package com.coinfolio.portfolio.data.wallets.connect

import com.coinfolio.portfolio.data.wallets.WalletTransport
import java.io.BufferedReader
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONException
import org.json.JSONObject

/**
 * [stream] up to [most] bytes; what is longer is an [IOException], so that no server can fill the phone's memory. A
 * bridge says a few bytes every few seconds, and one answer.
 */
internal class Capped(stream: InputStream, private val most: Int = MOST) : FilterInputStream(stream) {
    private var came = 0

    override fun read(): Int = super.read().also { if (it >= 0) count(1) }

    override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count(it) }

    private fun count(more: Int) {
        came += more
        if (came > most) throw IOException("The server said too much")
    }

    private companion object {
        const val MOST = 1024 * 1024
    }
}

/**
 * The bridge at [url]: a public server of a TON wallet where it and an app leave messages for each other, each sealed
 * for the other side alone. It learns that two boxes talk, and nothing of what they say. A message waits there for
 * some minutes, so an answer given while this app was asleep is not lost. [listen] opens the stream of messages at an
 * address, [transport] leaves one.
 */
class TonBridge(
    private val url: String,
    private val transport: WalletTransport,
    private val listen: (String) -> BufferedReader = ::stream,
) {
    /**
     * What [read] makes of a message for the box [box], given the box it came from and its text, once that is an
     * answer; messages it makes nothing of are passed over. Blocks until then, or fails with an [IOException] when the
     * bridge closes the stream or says nothing for a long time (the caller may listen again), or when nobody is
     * [waiting] any more: that is asked at each line, and the bridge sends one every few seconds.
     */
    fun answer(box: String, waiting: () -> Boolean, read: (String, String) -> WalletAnswer?): Answered {
        val answer = listen("$url/events?client_id=$box").use { lines ->
            lines.lineSequence().takeWhile { waiting() }.filter { it.startsWith(DATA) }
                .mapNotNull { message(it.removePrefix(DATA)) }
                .firstNotNullOfOrNull { (from, text) -> read(from, text)?.let { Answered(from, it) } }
        }
        return answer ?: throw IOException("The bridge ended the stream")
    }

    /** Leaves [message] of the box [from] for the box [to]. */
    fun send(from: String, to: String, message: String) {
        transport.post("$url/message?client_id=$from&to=$to&ttl=$KEPT_SECONDS", message)
    }

    /** The answer of the wallet with the box [from]. */
    class Answered(val from: String, val answer: WalletAnswer)

    private fun message(data: String): Pair<String, String>? = try {
        JSONObject(data).let { it.getString("from") to it.getString("message") }
    } catch (_: JSONException) {
        // The bridge's own «heartbeat», which says it is still there.
        null
    }

    private companion object {
        const val DATA = "data: "

        /** How long the bridge keeps a message nobody took. */
        const val KEPT_SECONDS = 300
        const val CONNECT_MILLIS = 15_000

        /** Longer than the bridge's «heartbeat»s are apart. */
        const val SILENCE_MILLIS = 60_000

        fun stream(address: String): BufferedReader {
            val connection = URL(address).openConnection() as HttpURLConnection
            connection.connectTimeout = CONNECT_MILLIS
            connection.readTimeout = SILENCE_MILLIS
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "text/event-stream")
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                connection.disconnect()
                throw IOException("HTTP $status from the bridge")
            }
            return Capped(connection.inputStream).bufferedReader()
        }
    }
}
