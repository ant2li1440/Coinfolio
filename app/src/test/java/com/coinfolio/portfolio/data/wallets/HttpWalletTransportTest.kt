package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.Exchanges
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The plain HTTP transport, against a small HTTP server on this computer (127.0.0.1; no outside network). */
class HttpWalletTransportTest {
    private class Route(val status: Int, val body: String, val delayMillis: Long = 0, val header: String = "")

    private val socket = ServerSocket(0, BACKLOG, InetAddress.getByName("127.0.0.1"))
    private val routes = ConcurrentHashMap<String, Route>()
    private val seen = CopyOnWriteArrayList<String>()

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { client.use { serve(it) } } }
            }
        }
    }

    @After fun stop() {
        socket.close()
    }

    private fun answer(path: String, status: Int, body: String, delayMillis: Long = 0) {
        routes[path] = Route(status, body, delayMillis)
    }

    private fun url(path: String) = "http://127.0.0.1:${socket.localPort}$path"

    /** Reads one request from [client], notes its method, content type and body, and answers as its route says. */
    private fun serve(client: Socket) {
        val input = client.getInputStream()
        val head = head(input).split("\r\n")
        val (method, path) = head.first().split(" ")
        val headers = head.drop(1).associate { it.substringBefore(":").lowercase() to it.substringAfter(":").trim() }
        val body = ByteArray(headers["content-length"]?.toInt() ?: 0)
        var read = 0
        while (read < body.size) read += input.read(body, read, body.size - read).also { check(it >= 0) }
        seen += "$method ${headers["content-type"]} ${body.toString(Charsets.UTF_8)}"
        val route = routes[path] ?: Route(NOT_FOUND, "")
        Thread.sleep(route.delayMillis)
        val bytes = route.body.toByteArray(Charsets.UTF_8)
        val status = "HTTP/1.1 ${route.status} Status\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n" +
            "${route.header}\r\n"
        client.getOutputStream().apply {
            write(status.toByteArray(Charsets.US_ASCII))
            write(bytes)
            flush()
        }
    }

    /** The request line and headers, up to the empty line after them. */
    private fun head(input: InputStream): String {
        val out = ByteArrayOutputStream()
        while (!out.toString(Charsets.US_ASCII.name()).endsWith("\r\n\r\n")) {
            val next = input.read()
            check(next >= 0)
            out.write(next)
        }
        return out.toString(Charsets.US_ASCII.name()).removeSuffix("\r\n\r\n")
    }

    @Test fun getReturnsTheBodyOfTheAnswer() {
        answer("/address/a", 200, """{"адрес":"a","sum":1}""")
        assertEquals("""{"адрес":"a","sum":1}""", HttpWalletTransport().get(url("/address/a")))
        assertEquals(listOf("GET null "), seen)
    }

    @Test fun postSendsTheJsonAndReturnsTheBodyOfTheAnswer() {
        answer("/rpc", 200, """[{"id":0,"result":"0x1"}]""")
        val json = """[{"jsonrpc":"2.0","id":0,"method":"eth_chainId","params":[]}]"""
        assertEquals("""[{"id":0,"result":"0x1"}]""", HttpWalletTransport().post(url("/rpc"), json))
        assertEquals(listOf("POST application/json $json"), seen)
    }

    @Test fun anAnswerOtherThan200IsAnError() {
        answer("/busy", 429, """{"error":"Too many requests"}""")
        val error = assertThrows(IOException::class.java) { HttpWalletTransport().get(url("/busy")) }
        assertEquals("HTTP 429 from 127.0.0.1", error.message)
        answer("/missing", 404, "Not found")
        assertThrows(IOException::class.java) { HttpWalletTransport().post(url("/missing"), "[]") }
    }

    /** An address, and still more the headers of an exchange's key, go to nobody an answer points to. */
    @Test fun nobodyIsAskedBecauseAnAnswerPointsThere() {
        answer("/elsewhere", 200, "{}")
        routes["/moved"] = Route(302, "", header = "Location: ${url("/elsewhere")}\r\n")
        val refusal = assertThrows(NodeRefusal::class.java) { HttpWalletTransport().get(url("/moved")) }
        assertEquals(302, refusal.status)
        assertEquals(302, Exchanges.http.send(url("/moved"), "GET", mapOf("X-KEY" to "key"), "").status)
        assertEquals(2, seen.size)
    }

    @Test fun aBusyNodeSaysHowLongToLeaveItAlone() {
        val said = mapOf(
            "" to null,
            "Retry-After: 120\r\n" to 120L,
            "Retry-After: Wed, 21 Oct 2026 07:28:00 GMT\r\n" to null,
        )
        for ((header, seconds) in said) {
            routes["/busy"] = Route(429, "", header = header)
            val refusal = assertThrows(NodeRefusal::class.java) { HttpWalletTransport().get(url("/busy")) }
            assertEquals(429, refusal.status)
            assertEquals(header, seconds, refusal.restSeconds)
        }
    }

    @Test fun anAnswerLargerThanTheLimitIsAnError() {
        answer("/ten", 200, "0123456789")
        answer("/eleven", 200, "0123456789A")
        assertEquals("0123456789", HttpWalletTransport(maxBytes = 10).get(url("/ten")))
        assertThrows(IOException::class.java) { HttpWalletTransport(maxBytes = 10).get(url("/eleven")) }
    }

    @Test fun anAnswerThatTakesTooLongIsAnError() {
        answer("/slow", 200, "{}", delayMillis = 3_000)
        val started = System.nanoTime()
        assertThrows(IOException::class.java) { HttpWalletTransport(timeoutMillis = 200).get(url("/slow")) }
        assertTrue((System.nanoTime() - started) / 1_000_000 < 2_500)
    }

    private companion object {
        const val BACKLOG = 8
        const val NOT_FOUND = 404
    }
}
