package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Answers of nodes that make no sense are failures to read, whatever is wrong with them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NodeAnswerTest {
    private val node = NodeAnswer("Koios")

    @Test fun whatIsUnderstoodIsPassedOn() = assertEquals(2, node.read("lists") { JSONArray("[1,[2]]").length() })

    /** Some answers hold what strangers wrote into a network: lists in lists without end must not end the app. */
    @Test fun anAnswerNestedWithoutEndIsAFailure() {
        val deep = "[".repeat(DEEP) + "]".repeat(DEEP)
        val failure = assertThrows(IOException::class.java) { node.read("a token") { JSONArray(deep) } }
        assertEquals("Koios answered a token nested too deep", failure.message)
        assertThrows(IOException::class.java) { node.read("a token") { JSONObject("""{"a":$deep}""") } }
    }

    @Test fun anotherShapeIsAFailureToo() {
        assertThrows(IOException::class.java) { node.read("a list") { JSONArray("{}") } }
        assertThrows(IOException::class.java) { node.read("a list") { error("nothing") } }
    }

    private companion object {
        const val DEEP = 200_000
    }
}
