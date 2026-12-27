package com.coinfolio.portfolio.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The corrections of an exchange's estimates as the phone keeps them: each exchange's by themselves, a change of
 * them said once ([ExchangeChanges]), gone with the exchange, and a file that is not theirs read as none.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangeCorrectionsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val binance = Exchanges.BINANCE
    private val okx = Exchanges.OKX
    private val earlier = Correction(1_800.0, "2023-05-10")
    private val cheaper = Correction(2_500.5)

    private fun file(exchange: String) = File(context.filesDir, "exchange-history/corrections-$exchange.json")

    /** How many changes [work] is said to make. */
    private fun changes(work: () -> Unit): Long {
        val before = ExchangeChanges.count.value
        work()
        return ExchangeChanges.count.value - before
    }

    @After fun nothingLeft() {
        File(context.filesDir, "exchange-history").deleteRecursively()
    }

    @Test fun anExchangeWithoutCorrectionsHasNone() {
        assertEquals(emptyMap<String, Correction>(), ExchangeCorrections.of(context, binance))
        assertFalse("Asking writes nothing", file(binance).exists())
    }

    @Test fun aCorrectionIsKeptUnderItsEstimateOfItsExchange() {
        assertTrue(ExchangeCorrections.keep(context, binance, "est_a", earlier))
        assertTrue(ExchangeCorrections.keep(context, binance, "est_b", cheaper))
        assertTrue(ExchangeCorrections.keep(context, okx, "est_a", cheaper))

        assertEquals(mapOf("est_a" to earlier, "est_b" to cheaper), ExchangeCorrections.of(context, binance))
        assertEquals(mapOf("est_a" to cheaper), ExchangeCorrections.of(context, okx))
        assertEquals(emptyMap<String, Correction>(), ExchangeCorrections.of(context, Exchanges.BYBIT))
    }

    @Test fun aLaterCorrectionOfTheSameEstimateTakesItsPlace() {
        ExchangeCorrections.keep(context, binance, "est_a", earlier)

        assertTrue(ExchangeCorrections.keep(context, binance, "est_a", cheaper))

        assertEquals(mapOf("est_a" to cheaper), ExchangeCorrections.of(context, binance))
    }

    @Test fun aCorrectionDroppedIsGoneAndTheOthersStay() {
        ExchangeCorrections.keep(context, binance, "est_a", earlier)
        ExchangeCorrections.keep(context, binance, "est_b", cheaper)

        assertTrue(ExchangeCorrections.drop(context, binance, "est_a"))

        assertEquals(mapOf("est_b" to cheaper), ExchangeCorrections.of(context, binance))
    }

    @Test fun theFileIsVersionOneOfItsText() {
        ExchangeCorrections.keep(context, binance, "est_a", earlier)
        ExchangeCorrections.keep(context, binance, "est_b", cheaper)

        assertEquals(
            """{"version":1,"corrections":{"est_a":{"price":1800,"date":"2023-05-10"},"est_b":{"price":2500.5}}}""",
            file(binance).readText(),
        )
    }

    @Test fun aFileOfVersionOneIsReadAsItWasWritten() {
        file(binance).apply { parentFile!!.mkdirs() }.writeText(
            """{"version":1,"corrections":{"est_a":{"price":1800,"date":"2023-05-10"},"est_b":{"price":2500.5}}}""",
        )

        assertEquals(mapOf("est_a" to earlier, "est_b" to cheaper), ExchangeCorrections.of(context, binance))
    }

    @Test fun eachChangeIsSaidOnceAndWhatChangesNothingIsNot() {
        assertEquals(1, changes { ExchangeCorrections.keep(context, binance, "est_a", earlier) })
        assertEquals("The same again", 0, changes {
            assertTrue(ExchangeCorrections.keep(context, binance, "est_a", Correction(1_800.0, "2023-05-10")))
        })
        assertEquals(1, changes { ExchangeCorrections.keep(context, binance, "est_a", cheaper) })
        assertEquals(1, changes { ExchangeCorrections.drop(context, binance, "est_a") })
        assertEquals("One that is not kept", 0, changes {
            assertTrue(ExchangeCorrections.drop(context, binance, "est_a"))
        })
        assertEquals(0, changes { ExchangeCorrections.of(context, binance) })
    }

    @Test fun theyAreGoneWithTheirExchangeAndAnothersStay() {
        ExchangeCorrections.keep(context, binance, "est_a", earlier)
        ExchangeCorrections.keep(context, okx, "est_a", cheaper)

        Exchanges.disconnect(context, binance)

        assertFalse(file(binance).exists())
        assertEquals(emptyMap<String, Correction>(), ExchangeCorrections.of(context, binance))
        assertEquals(mapOf("est_a" to cheaper), ExchangeCorrections.of(context, okx))
    }

    @Test fun aFileThatIsNotTheirsReadsAsNone() {
        val texts = listOf(
            "",
            "not json",
            """{"version":2,"corrections":{"est_a":{"price":1800}}}""",
            """{"corrections":{"est_a":{"price":1800}}}""",
            """{"version":1}""",
            """{"version":1,"corrections":{"est_a":{"date":"2023-05-10"}}}""",
            """{"version":1,"corrections":{"est_a":1800}}""",
        )
        for (text in texts) {
            file(binance).apply { parentFile!!.mkdirs() }.writeText(text)
            assertEquals(text, emptyMap<String, Correction>(), ExchangeCorrections.of(context, binance))
        }
    }

    @Test fun aFileLargerThanTheyWriteReadsAsNone() {
        val padding = " ".repeat(1024 * 1024)
        file(binance).apply { parentFile!!.mkdirs() }
            .writeText("""{"version":1,"corrections":{"est_a":{"price":1800}}}$padding""")

        assertEquals(emptyMap<String, Correction>(), ExchangeCorrections.of(context, binance))
    }

    @Test fun aFileJustWithinWhatTheyWriteIsRead() {
        val text = """{"version":1,"corrections":{"est_a":{"price":1800}}}"""
        file(binance).apply { parentFile!!.mkdirs() }.writeText(text + " ".repeat(1024 * 1024 - text.length))

        assertEquals(mapOf("est_a" to Correction(1_800.0)), ExchangeCorrections.of(context, binance))
    }

    @Test fun aCorrectionThatCannotBeWrittenIsSaidSoAndWhatWasKeptStays() {
        ExchangeCorrections.keep(context, binance, "est_a", earlier)
        // Where the new file is written first, there is a folder that is not empty: it cannot be.
        val inTheWay = File(context.filesDir, "exchange-history/corrections-$binance.json.new").apply { mkdirs() }
        File(inTheWay, "kept").writeText("")

        try {
            assertEquals(0, changes { assertFalse(ExchangeCorrections.keep(context, binance, "est_b", cheaper)) })
            assertEquals(0, changes { assertFalse(ExchangeCorrections.drop(context, binance, "est_a")) })
            assertEquals(mapOf("est_a" to earlier), ExchangeCorrections.of(context, binance))
        } finally {
            inTheWay.deleteRecursively()
        }
    }
}
