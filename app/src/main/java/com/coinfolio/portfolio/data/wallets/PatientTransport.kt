package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/** A node's answer other than 200: its [status], and for how many seconds it asked not to be asked, if it said. */
class NodeRefusal(host: String, val status: Int, val restSeconds: Long? = null) : IOException("HTTP $status from $host")

/**
 * Asks the public nodes by [nodes] the way free nodes want to be asked. A node that is busy or refuses for too many
 * questions (HTTP 429 and 5xx) or breaks the connection is asked again after a pause, each pause longer than the last.
 * One that still refuses, or did not answer in time, is then left alone for a while — a minute, twice as long each
 * time in a row, or as long as it said — and what is asked of it meanwhile fails at once: the other addresses of a
 * refresh do not wait for a node known to be down. Without a network nothing is asked twice. Every question is only a
 * question, so asking it again changes nothing. [clock] tells milliseconds that only go up, and [pause] waits so many;
 * nodes may be asked from several threads at once.
 */
class PatientTransport(
    private val nodes: WalletTransport,
    private val clock: () -> Long = { System.nanoTime() / NANOS },
    private val pause: (Long) -> Unit = Thread::sleep,
) : WalletTransport {
    /** A node left alone until [until] on [clock], [times] in a row by now, for [reason]. */
    private class Rest(val until: Long, val times: Int, val reason: String)

    private val rests = HashMap<String, Rest>()

    override fun get(url: String): String = ask(URL(url).host) { nodes.get(url) }

    override fun post(url: String, json: String): String = ask(URL(url).host) { nodes.post(url, json) }

    private fun ask(host: String, question: () -> String): String {
        val rest = synchronized(rests) { rests[host] }
        if (rest != null && clock() < rest.until) throw IOException("${rest.reason} (left alone for now)")
        var asked = 0
        while (true) {
            try {
                return answered(host, question())
            } catch (e: IOException) {
                val wait = PAUSES.getOrNull(asked++)
                if (wait == null || !passing(e, wait)) throw failed(host, e)
                pause(wait)
            }
        }
    }

    /** Whether [failure] may be over after [wait]: a node that is busy for no longer, or a connection that broke. */
    private fun passing(failure: IOException, wait: Long): Boolean = when (failure) {
        is NodeRefusal -> failure.busy && failure.restMillis <= wait
        is SocketTimeoutException, is UnknownHostException, is AnswerTooLarge -> false
        else -> true
    }

    private fun answered(host: String, answer: String): String {
        synchronized(rests) { rests.remove(host) }
        return answer
    }

    /** [failure], after which [host] is left alone if it is busy or silent, not if the phone is offline. */
    private fun failed(host: String, failure: IOException): IOException {
        if (failure is SocketTimeoutException || (failure as? NodeRefusal)?.busy == true) {
            val told = (failure as? NodeRefusal)?.restMillis ?: 0
            synchronized(rests) {
                val times = (rests[host]?.times ?: 0) + 1
                val own = REST shl minOf(times - 1, DOUBLINGS)
                val rest = maxOf(told, own).coerceAtMost(LONGEST_REST)
                rests[host] = Rest(clock() + rest, times, failure.message ?: "No answer from $host")
            }
        }
        return failure
    }

    private val NodeRefusal.busy: Boolean get() = status == TOO_MANY || status >= SERVER_ERRORS
    private val NodeRefusal.restMillis: Long get() = (restSeconds ?: 0) * MILLIS

    private companion object {
        const val NANOS = 1_000_000L
        const val MILLIS = 1_000L
        const val TOO_MANY = 429
        const val SERVER_ERRORS = 500

        /** The pauses before a node is asked again, in milliseconds. */
        val PAUSES = longArrayOf(700, 2_500)

        /** How long a node is first left alone, how many times that doubles, and the longest it is, in milliseconds. */
        const val REST = 60_000L
        const val DOUBLINGS = 4
        const val LONGEST_REST = 15 * 60_000L
    }
}
