package com.coinfolio.portfolio.data

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The price proxy's real HTTP against a one-request server on this machine: what is sent, what is taken. */
class ProxyHttpTest {
    /** Answers one request with [response] and keeps the request's head (request line and headers). */
    private class OneAnswer(private val response: ByteArray) : AutoCloseable {
        private val socket = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        val address = "http://127.0.0.1:${socket.localPort}"

        @Volatile var head: List<String> = emptyList()

        private val thread = Thread {
            try {
                socket.accept().use { client ->
                    val reader = client.getInputStream().bufferedReader()
                    head = generateSequence { reader.readLine()?.takeIf { it.isNotEmpty() } }.toList()
                    client.getOutputStream().write(response)
                    client.getOutputStream().flush()
                }
            } catch (ignored: IOException) {
                // The client stopped reading (an answer too large) or the test closed the server.
            }
        }.apply {
            isDaemon = true
            start()
        }

        override fun close() {
            socket.close()
            thread.join(JOIN_MS)
        }
    }

    private fun answer(status: String, body: ByteArray, headers: String = "") =
        ("HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\n" +
            "Connection: close\r\n$headers\r\n").toByteArray() + body

    private fun refused(server: OneAnswer): IOException {
        try {
            LiveProxyHttp.get("${server.address}/v1/markets?ids=bitcoin", "app-token")
        } catch (e: IOException) {
            return e
        }
        fail("the answer was taken")
        throw AssertionError()
    }

    @Test fun aGetWithTheTokenAndTheBodyOfA200Answer() {
        val body = """[{"id":"bitcoin","current_price":68400.5}]"""
        OneAnswer(answer("200 OK", body.toByteArray())).use { server ->
            assertEquals(body, LiveProxyHttp.get("${server.address}/v1/markets?ids=bitcoin%2Cethereum", "app-token"))
            assertEquals("GET /v1/markets?ids=bitcoin%2Cethereum HTTP/1.1", server.head.first())
            assertTrue(server.head.toString(), "X-Firebase-AppCheck: app-token" in server.head)
            assertTrue(server.head.toString(), "Accept: application/json" in server.head)
        }
    }

    @Test fun anyOtherAnswerIsAnError() {
        for (status in listOf("401 Unauthorized", "503 Service Unavailable", "204 No Content")) {
            OneAnswer(answer(status, """{"error":"app-check"}""".toByteArray())).use { server ->
                assertEquals("price proxy: HTTP ${status.substringBefore(' ')}", refused(server).message)
            }
        }
    }

    @Test fun aRedirectIsNotFollowed() {
        OneAnswer(answer("200 OK", "[]".toByteArray())).use { elsewhere ->
            val moved = answer("302 Found", ByteArray(0), "Location: ${elsewhere.address}/v1/markets?ids=bitcoin\r\n")
            OneAnswer(moved).use { server ->
                assertEquals("price proxy: HTTP 302", refused(server).message)
            }
            assertTrue("the other server was not asked", elsewhere.head.isEmpty())
        }
    }

    @Test fun anAnswerOverOneMegabyteIsAnError() {
        OneAnswer(answer("200 OK", ByteArray(ONE_MB + 1) { ' '.code.toByte() })).use { server ->
            assertEquals("price proxy: answer too large", refused(server).message)
        }
        val most = ByteArray(ONE_MB) { ' '.code.toByte() }
        OneAnswer(answer("200 OK", most)).use { server ->
            assertEquals(ONE_MB, LiveProxyHttp.get("${server.address}/v1/markets?ids=a", "t").length)
        }
    }

    private companion object {
        const val ONE_MB = 1024 * 1024
        const val JOIN_MS = 5_000L
    }
}
