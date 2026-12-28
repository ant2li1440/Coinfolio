package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

/** Which failures of a node are worth another question, after how long, and when it is left alone. */
class PatientTransportTest {
    private var now = 1_000L
    private val pauses = mutableListOf<Long>()
    private val asked = mutableListOf<String>()

    /** What the nodes do with the next questions, one after another; then they answer «ok». */
    private val failures = ArrayDeque<IOException>()

    private val nodes = object : WalletTransport {
        override fun get(url: String): String = answer("GET $url")

        override fun post(url: String, json: String): String = answer("POST $url $json")

        private fun answer(question: String): String {
            asked += question
            failures.removeFirstOrNull()?.let { throw it }
            return "ok"
        }
    }

    private val patient = PatientTransport(nodes, { now }) { pauses += it }

    private fun busy(status: Int = 429, rest: Long? = null) = NodeRefusal("node.org", status, rest)

    /** What came of asking `node.org`, or [url]. */
    private fun ask(url: String = NODE): String = try {
        patient.get(url)
    } catch (e: IOException) {
        "${e.message}"
    }

    /** Has the node refuse [times] questions in a row, each three times over, a rest apart. */
    private fun refuse(vararg rests: Long) {
        for (rest in rests) {
            failures += List(3) { busy() }
            assertEquals("HTTP 429 from node.org", ask())
            now += rest
        }
    }

    @Test fun aNodeThatAnswersIsAskedOnce() {
        assertEquals("ok", patient.get(NODE))
        assertEquals("ok", patient.post(NODE, "[1]"))
        assertEquals(listOf("GET $NODE", "POST $NODE [1]"), asked)
        assertEquals(emptyList<Long>(), pauses)
    }

    @Test fun aBusyNodeIsAskedAgainAfterLongerAndLongerPauses() {
        for (failure in listOf(busy(429), busy(500), busy(503), IOException("Connection reset"))) {
            pauses.clear()
            asked.clear()
            failures += listOf(failure, failure)
            assertEquals("$failure", "ok", patient.post(NODE, "[1]"))
            assertEquals(List(3) { "POST $NODE [1]" }, asked)
            assertEquals(listOf(700L, 2_500L), pauses)
        }
    }

    /** What another question would not change is told at once: a wrong question, a phone without a network. */
    @Test fun aFailureThatWouldOnlyRepeatIsToldAtOnce() {
        val silent = SocketTimeoutException("Read timed out")
        for (failure in listOf(busy(400), busy(404), UnknownHostException("node.org"), silent, AnswerTooLarge(9))) {
            asked.clear()
            failures += failure
            assertSame(failure, assertThrows(IOException::class.java) { patient.get(NODE) })
            assertEquals(1, asked.size)
            now += LATER
        }
        assertEquals(emptyList<Long>(), pauses)
    }

    @Test fun aNodeThatKeepsRefusingIsLeftAloneForAWhile() {
        refuse(0)
        asked.clear()

        now += 59_999
        assertEquals("HTTP 429 from node.org (left alone for now)", ask())
        assertEquals("ok", ask("https://other.org/"))
        assertEquals("ok", patient.post("https://third.org/", "[1]"))
        assertThrows(IOException::class.java) { patient.post(NODE, "[1]") }
        val others = listOf("GET https://other.org/", "POST https://third.org/ [1]")
        assertEquals("Only the other nodes are asked", others, asked)

        now += 1
        assertEquals("ok", ask())
    }

    @Test fun aSilentNodeIsLeftAloneToo() {
        failures += SocketTimeoutException("Read timed out")
        assertEquals("Read timed out", ask())
        assertEquals("Read timed out (left alone for now)", ask())
        assertEquals(1, asked.size)
    }

    /** A phone that was offline, or a question the node does not take, says nothing about the node. */
    @Test fun aNodeThatIsNotToBlameIsAskedTheNextTime() {
        for (failure in listOf(UnknownHostException("node.org"), busy(404))) {
            failures += failure
            ask()
            assertEquals("ok", ask())
        }
        failures += List(3) { IOException("Connection reset") }
        assertEquals("Connection reset", ask())
        assertEquals("ok", ask())
    }

    @Test fun eachTimeInARowANodeIsLeftAloneTwiceAsLong() {
        refuse(60_000, 120_000, 240_000, 480_000)
        repeat(3) {
            refuse(LONGEST - 1)
            assertEquals("Never longer than a quarter of an hour", "HTTP 429 from node.org (left alone for now)", ask())
            now += 1
        }
        assertEquals("ok", ask())

        refuse(60_000)
        assertEquals("An answer in between starts anew", "ok", ask())
    }

    @Test fun aNodeIsLeftAloneAsLongAsItAsked() {
        failures += busy(rest = 300)
        assertEquals("HTTP 429 from node.org", ask())
        assertEquals("Not asked again sooner", 1, asked.size)
        now += 299_999
        assertEquals("HTTP 429 from node.org (left alone for now)", ask())
        now += 1
        assertEquals("ok", ask())

        failures += busy(rest = 1_000_000)
        ask()
        now += LONGEST
        assertEquals("But never for good", "ok", ask())
    }

    /** A node that asks for a second or less is asked again as any busy one. */
    @Test fun aShortRestIsWaitedOut() {
        failures += listOf(busy(rest = 0), busy(rest = 2))
        assertEquals("ok", ask())
        assertEquals(listOf(700L, 2_500L), pauses)
    }

    private companion object {
        const val NODE = "https://node.org/api/address/1"
        const val LATER = 60_000L
        const val LONGEST = 15 * 60_000L
    }
}
