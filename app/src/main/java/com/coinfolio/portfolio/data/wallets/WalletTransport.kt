package com.coinfolio.portfolio.data.wallets

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * How the app asks a network's public node about an address: the body of a 200 answer, or an [IOException] for
 * anything else (no connection, another status — a [NodeRefusal] —, an answer too large). Only public addresses are
 * ever sent.
 */
interface WalletTransport {
    /** The body of the answer to a GET of [url]. */
    fun get(url: String): String

    /** The body of the answer to a POST of the JSON [json] to [url]. */
    fun post(url: String, json: String): String
}

/** An answer of more than [bytes] bytes, which is not read any further. */
class AnswerTooLarge(bytes: Int) : IOException("The answer is larger than $bytes bytes")

/**
 * [WalletTransport] over plain HTTP connections, waiting at most [timeoutMillis] to connect and as long again for
 * each read, and reading at most [maxBytes] of an answer: the largest answer, every token account of a Solana address
 * that thousands were sent to, is within that, and a larger one is refused rather than read whole into memory.
 */
class HttpWalletTransport(
    private val timeoutMillis: Int = TIMEOUT_MILLIS,
    private val maxBytes: Int = MAX_BYTES,
) : WalletTransport {
    override fun get(url: String): String = exchange(url, null)

    override fun post(url: String, json: String): String = exchange(url, json.toByteArray(Charsets.UTF_8))

    private fun exchange(url: String, body: ByteArray?): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = timeoutMillis
            connection.readTimeout = timeoutMillis
            // The address is told to this node alone, never to where an answer points.
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                val rest = connection.getHeaderField("Retry-After")?.trim()?.toLongOrNull()
                throw NodeRefusal(URL(url).host, status, rest)
            }
            return connection.inputStream.use { read(it) }
        } finally {
            connection.disconnect()
        }
    }

    private fun read(input: InputStream): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (out.size() + count > maxBytes) throw AnswerTooLarge(maxBytes)
            out.write(buffer, 0, count)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private companion object {
        const val TIMEOUT_MILLIS = 15_000
        const val MAX_BYTES = 4 * 1024 * 1024
        const val BUFFER = 16 * 1024
    }
}
