package com.coinfolio.portfolio.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A connected key is asked again, once a day, whether it still only reads. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangeKeyCheckTest {
    private var now = 1_700_000_000_000
    private var asked = 0
    private var answer: Exchanges.ExchangeException? = null
    private val check = ExchangeKeyCheck(RuntimeEnvironment.getApplication().getSharedPreferences("c", 0)) { now }
    private val client = object : Exchanges.Client {
        override fun verify() {
            asked++
            answer?.let { throw it }
        }

        override fun balances() = emptyMap<String, Double>()

        override fun prices(assets: Set<String>) = emptyMap<String, Double>()
    }

    @Test fun aKeyIsAskedAgainAfterADay() {
        check.passed("okx")
        now += DAY - 1
        check.again("okx", client)
        assertEquals("Asked less than a day ago", 0, asked)
        now += 1
        check.again("okx", client)
        check.again("okx", client)
        assertEquals(1, asked)
        check.again("kraken", client)
        assertEquals("One connected before keys were asked again", 2, asked)
    }

    @Test fun aKeyThatMayDoMoreIsRefusedUntilItMayNot() {
        answer = Exchanges.KeyNotReadOnly("more")
        repeat(2) { assertThrows(Exchanges.KeyNotReadOnly::class.java) { check.again("okx", client) } }
        answer = null
        check.again("okx", client)
        check.again("okx", client)
        assertEquals(3, asked)
    }

    @Test fun anExchangeThatDoesNotAnswerIsAskedTheNextTime() {
        answer = Exchanges.ExchangeException("no internet")
        check.again("okx", client)
        check.again("okx", client)
        assertEquals(2, asked)
    }

    /** The phone's date set back must not keep a key unasked for years. */
    @Test fun aCheckInTheFutureCountsForNothing() {
        check.passed("okx")
        now -= DAY
        check.again("okx", client)
        assertEquals(1, asked)
    }

    private companion object {
        const val DAY = 24 * 60 * 60 * 1000L
    }
}
