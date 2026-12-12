package com.coinfolio.portfolio.data

import android.content.Context
import com.coinfolio.portfolio.AppContainer
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Settings saved by earlier versions are read back, and new writes land in the same file and keys. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsRepositoryTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val repository = AppContainer.of(context).settings

    @After fun reset() { Formats.rounded = false; Formats.currency = "USD" }

    @Test fun readsWhatActivityPreferencesSaved() {
        // Earlier versions wrote these through Activity.getPreferences() in MainActivity.
        val activity = Robolectric.buildActivity(MainActivity::class.java).get()
        activity.getPreferences(Context.MODE_PRIVATE).edit()
            .putBoolean("roundAmounts", true).putString("displayCurrency", "EUR")
            .putBoolean("autoMarketPrices", false).putInt("priceMinutes", 30).commit()
        repository.applyDisplayFormat()
        assertTrue(Formats.rounded)
        assertEquals("EUR", Formats.currency)
        assertFalse(repository.autoPrices())
        assertEquals(30, repository.priceMinutes())
    }

    @Test fun writesTheSameFileAndKeys() {
        repository.setRounded(true)
        repository.setCurrency("RUB")
        repository.setAutoPrices(false)
        repository.setPriceMinutes(15)
        val saved = context.getSharedPreferences("MainActivity", Context.MODE_PRIVATE)
        assertTrue(saved.getBoolean("roundAmounts", false))
        assertEquals("RUB", saved.getString("displayCurrency", null))
        assertFalse(saved.getBoolean("autoMarketPrices", true))
        assertEquals(15, saved.getInt("priceMinutes", 0))
    }

    @Test fun defaultsOnAFreshInstall() {
        repository.applyDisplayFormat()
        assertFalse(Formats.rounded)
        assertEquals("USD", Formats.currency)
        assertTrue(repository.autoPrices())
        assertEquals(5, repository.priceMinutes())
    }
}
