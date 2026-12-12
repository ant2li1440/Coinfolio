package com.coinfolio.portfolio

import android.os.LocaleList
import android.telephony.TelephonyManager
import com.coinfolio.portfolio.domain.Deal
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The currency of the country the phone is in: by its SIM card, else by the phone's region. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LocalCurrencyTest {
    private val app = RuntimeEnvironment.getApplication()
    private val languages = LocaleList.getDefault()

    @After fun restore() = LocaleList.setDefault(languages)

    /** The phone with a SIM card of [sim] ("" for none) and its first language of [region]. */
    private fun phone(sim: String, region: String) {
        shadowOf(app.getSystemService(TelephonyManager::class.java)).setSimCountryIso(sim)
        LocaleList.setDefault(LocaleList(Locale("en", region)))
    }

    @Test fun aCountryGivesItsCurrencyInEitherCase() {
        assertEquals("ILS", LocalCurrency.ofCountry("il"))
        assertEquals("EUR", LocalCurrency.ofCountry("DE"))
        assertEquals("RUB", LocalCurrency.ofCountry("ru"))
        assertEquals("GBP", LocalCurrency.ofCountry("gb"))
    }

    @Test fun onlyACurrencyAPurchaseCanBePaidInIsOffered() {
        assertNull("USD is first already", LocalCurrency.ofCountry("us"))
        assertNull("tenge: CoinGecko does not quote it", LocalCurrency.ofCountry("kz"))
        assertNull("Antarctica has no currency", LocalCurrency.ofCountry("aq"))
        assertNull("no such country", LocalCurrency.ofCountry("xx"))
        assertNull(LocalCurrency.ofCountry(""))
        assertNull(LocalCurrency.ofCountry("isr"))
        assertNull(LocalCurrency.ofCountry(null))
    }

    @Test fun theSimCardsCountryComesBeforeThePhonesRegion() {
        assertEquals("ILS", LocalCurrency.of("il", "DE"))
        assertEquals("a phone without a SIM card", "EUR", LocalCurrency.of("", "DE"))
        assertEquals("EUR", LocalCurrency.of(null, "DE"))
        assertNull("a SIM card of the US offers none", LocalCurrency.of("us", "DE"))
        assertNull("no SIM card, no region", LocalCurrency.of("", ""))
    }

    @Test fun thePhoneSaysItsSimCardAndRegion() {
        phone("il", "DE")
        assertEquals("ILS", LocalCurrency.of(app))
        phone("", "DE")
        assertEquals("EUR", LocalCurrency.of(app))
        phone("", "US")
        assertNull(LocalCurrency.of(app))
    }

    @Test fun theLocalCurrencyIsMovedRightAfterTheFirstOnes() {
        val codes = listOf("USD", "BTC") + Deal.CURRENCIES
        val offered = LocalCurrency.offered(codes, 2, "ILS")
        assertEquals(listOf("USD", "BTC", "ILS", "AED", "ARS"), offered.take(5))
        assertEquals("nothing is lost or doubled", codes.sorted(), offered.sorted())
        assertEquals(codes, LocalCurrency.offered(codes, 2, null))
        assertEquals("not in the list", codes, LocalCurrency.offered(codes, 2, "KZT"))
        assertEquals("among the first already", codes, LocalCurrency.offered(codes, 2, "BTC"))
        val purchase = LocalCurrency.offered(listOf("USD") + Deal.CURRENCIES, 1, "ZAR")
        assertEquals("the last one", listOf("USD", "ZAR", "AED"), purchase.take(3))
    }
}
