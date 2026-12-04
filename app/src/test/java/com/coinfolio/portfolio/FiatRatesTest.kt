package com.coinfolio.portfolio

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Saved fiat rates: the stored JSON stays as before, and only positive rates are read back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FiatRatesTest {
    private val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("fiat-test", Context.MODE_PRIVATE)
        .also { it.edit().clear().commit() }

    @Test fun ratesReadBackAsSaved() {
        FiatRates.save(prefs, mapOf("EUR" to .92, "RUB" to 91.5))
        assertEquals(mapOf("EUR" to .92, "RUB" to 91.5), FiatRates.load(prefs))
    }

    @Test fun theStoredValueIsAPlainJsonObjectUnderTheOldKey() {
        prefs.edit().putString("fiatRates", "{\"EUR\":0.9,\"GBP\":0,\"JPY\":-1,\"XX\":\"text\"}").commit()
        assertEquals(mapOf("EUR" to .9), FiatRates.load(prefs))
    }

    @Test fun nothingSavedOrDamagedGivesNull() {
        assertNull(FiatRates.load(prefs))
        prefs.edit().putString("fiatRates", "{broken").commit()
        assertNull(FiatRates.load(prefs))
    }
}
