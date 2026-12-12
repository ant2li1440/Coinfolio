package com.coinfolio.portfolio.data

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The rate the purchase form fills in, looked up off the main thread (DealRateSearch). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DealRateSearchTest {
    private val day: LocalDate = LocalDate.of(2026, 3, 15)

    /** CoinGecko as the test has it: 1.25 for EUR, no rate for any other currency. */
    private val finder = DealRateFinder { currency, asked ->
        if (currency != "EUR") throw IOException("У CoinGecko нет курса $currency на эту дату. Укажите курс сами.")
        DealRates.Rate(1.25, asked, PriceSource.COINGECKO)
    }

    @Test fun aRateOrTheReasonThereIsNoneComesOnTheMainThread() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val search = DealRateSearch(finder, Dispatchers.Unconfined)
        val answers = mutableListOf<String>()
        val main = mutableListOf<Boolean>()
        search.rateIn(activity.lifecycleScope, "EUR", day) { rate, problem ->
            answers += "${rate?.usd} ${rate?.day} ${rate?.source} $problem"
            main += Looper.myLooper() == Looper.getMainLooper()
        }
        search.rateIn(activity.lifecycleScope, "GBP", day) { rate, problem ->
            answers += "${rate?.usd} $problem"
            main += Looper.myLooper() == Looper.getMainLooper()
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(
            listOf(
                "1.25 2026-03-15 COINGECKO null",
                "null У CoinGecko нет курса GBP на эту дату. Укажите курс сами.",
            ),
            answers,
        )
        assertEquals(listOf(true, true), main)
    }

    @Test fun aLookupCancelledBeforeItIsAnsweredAnswersNothing() {
        val coinGecko = StandardTestDispatcher()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val answers = mutableListOf<String>()
        val asked = mutableListOf<String>()
        val search = DealRateSearch({ currency, on ->
            asked += "$currency $on"
            DealRates.Rate(1.25, on, PriceSource.COINGECKO)
        }, coinGecko)
        search.rateIn(scope, "EUR", day) { rate, problem -> answers += "$rate $problem" }
        scope.cancel()
        coinGecko.scheduler.runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Nothing answered after the cancel: $answers", answers.isEmpty())
        assertTrue("Not asked once cancelled: $asked", asked.isEmpty())
    }
}
