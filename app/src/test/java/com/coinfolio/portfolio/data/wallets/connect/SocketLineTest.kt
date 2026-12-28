package com.coinfolio.portfolio.data.wallets.connect

import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The line to a real web socket, on this computer. */
class SocketLineTest {
    private val server = MockWebServer()
    private val client = OkHttpClient()
    private val heard = LinkedBlockingQueue<String>()

    /** Answers each text with the same in capitals, and closes the line at «bye». */
    private val echo = object : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) {
            heard += text
            if (text == "bye") webSocket.close(4_001, "over") else webSocket.send(text.uppercase())
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            heard += "closed $code"
            webSocket.close(code, null)
        }
    }

    @After fun close() {
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
        server.shutdown()
    }

    private fun line(answer: MockResponse): SocketLine {
        server.enqueue(answer)
        return SocketLine(server.url("/?a=1").toString(), client)
    }

    private fun said() = heard.poll(5, TimeUnit.SECONDS)

    @Test fun textsGoBothWaysUntilItIsClosed() = runBlocking {
        val line = line(MockResponse().withWebSocketUpgrade(echo))
        line.send("one")
        line.send("two")
        assertEquals(listOf("ONE", "TWO"), withTimeout(5_000) { listOf(line.next(), line.next()) })
        line.send("last")
        line.close()
        assertEquals("What was sent before still goes out", listOf("one", "two", "last"), List(3) { said() })
        assertEquals("closed 1000", said())
        assertEquals("/?a=1", server.takeRequest().path)
        assertThrows(IOException::class.java) { line.send("late") }
        Unit
    }

    @Test fun aLineTheServerClosesIsBroken() {
        val line = line(MockResponse().withWebSocketUpgrade(echo))
        line.send("bye")
        assertEquals("The relay closed the line: 4001", failure(line))
    }

    @Test fun aServerThatDoesNotLetInIsAFailure() {
        assertEquals("The line to the relay broke: 401", failure(line(MockResponse().setResponseCode(401))))
    }

    /** A server cannot fill the phone's memory: neither with one text nor with many. */
    @Test fun aServerThatSaysTooMuchIsHungUpOn() {
        val long = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send("x".repeat(512 * 1024 + 1))
            }
        }
        assertEquals("The relay said too much", failure(line(MockResponse().withWebSocketUpgrade(long))))
        val much = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                repeat(200) { webSocket.send("$it") }
            }
        }
        val line = line(MockResponse().withWebSocketUpgrade(much))
        val said = mutableListOf<String>()
        Thread.sleep(500)
        val why = assertThrows(IOException::class.java) {
            runBlocking { withTimeout(5_000) { while (true) said += line.next() } }
        }
        assertEquals("The relay said too much", why.message)
        assertEquals("What came first is read still", List(64) { "$it" }, said)
    }

    private fun failure(line: SocketLine): String? {
        val why = assertThrows(IOException::class.java) { runBlocking { withTimeout(5_000) { line.next() } } }
        assertTrue(why.toString(), why.message != null)
        line.close()
        return why.message
    }
}
