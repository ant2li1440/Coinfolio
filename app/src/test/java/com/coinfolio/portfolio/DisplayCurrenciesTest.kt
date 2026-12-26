package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import android.telephony.TelephonyManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.domain.Deal
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * The list of the display currencies, as «USD ▾» on the home page and «Внешний вид» open it: USD and BTC first, then
 * the currency of the country the phone is in (here none: a phone without a SIM card, set to the US), then every
 * currency a purchase can be paid in, by code, each with its name in the app's language.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DisplayCurrenciesTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }

    /** Shows a dialog as the app does (PageGraph): styled, and with what Compose needs in a dialog. */
    private val shower = AccountDialogs(activity, kit, motion) { false }
    private val chosen = mutableListOf<String>()

    @Before fun russian() = AppLanguage.use(false)

    @After fun restore() {
        shower.dismissAll()
        compose.waitForIdleIfShown()
        AppLanguage.use(false)
    }

    /** The list opened with [current] checked. */
    private fun open(current: String): Dialog {
        DisplayCurrencies.choose(shower.question(), activity, current) { chosen += it }
        shadowOf(Looper.getMainLooper()).idle()
        return ShadowDialog.getLatestDialog()
    }

    @Test fun usdBitcoinAndEtherFirstThenEveryCurrencyOfADealByCode() {
        assertEquals(listOf("USD", "BTC", "ETH") + Deal.CURRENCIES, DisplayCurrencies.codes(null))
        val list = open("USD")
        assertEquals("Валюта отображения", UiDialogs.title(list))
        val rows = UiDialogs.items(list)
        assertEquals("USD, BTC, ETH and 44 more", 47, rows.size)
        assertEquals(listOf("USD — доллар США", "BTC — биткоин", "ETH — эфириум", "AED — дирхам ОАЭ"), rows.take(4))
        assertEquals(DisplayCurrencies.codes(null), rows.map { it.substringBefore(" — ") })
        assertTrue(rows.toString(), rows.containsAll(listOf("EUR — евро", "RUB — российский рубль")))
        assertTrue(rows.toString(), rows.contains("ILS — новый израильский шекель"))
        assertEquals("USD is checked", 0, UiDialogs.chosen(list))
    }

    /** A phone with a SIM card of Israel: the shekel comes right after the two coins, and only there. */
    @Test fun theCurrencyOfTheCountryThePhoneIsInComesRightAfterTheCoins() {
        shadowOf(activity.getSystemService(TelephonyManager::class.java)).setSimCountryIso("il")
        val rows = UiDialogs.items(open("USD"))
        val coins = listOf("USD — доллар США", "BTC — биткоин", "ETH — эфириум")
        val first = coins + listOf("ILS — новый израильский шекель", "AED — дирхам ОАЭ")
        assertEquals(first, rows.take(5))
        assertEquals("Nothing more, nothing less", 47, rows.toSet().size)
        assertEquals(listOf("USD", "BTC", "ETH", "ILS"), DisplayCurrencies.codes("ILS").take(4))
    }

    @Test fun theCurrencyShownIsCheckedAndTheOneTappedIsChosen() {
        val list = open("ILS")
        val rows = UiDialogs.items(list)
        assertEquals("ILS — новый израильский шекель", rows[UiDialogs.chosen(list)])
        assertTrue(UiDialogs.choose(list, rows.indexOf("BTC — биткоин")))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("BTC"), chosen)
        assertFalse("The list closes", list.isShowing)
    }

    @Test fun etherIsChosenFromTheListAndCheckedWhenShown() {
        val list = open("ETH")
        val rows = UiDialogs.items(list)
        assertEquals("ETH — эфириум", rows[UiDialogs.chosen(list)])
        assertTrue(UiDialogs.choose(list, rows.indexOf("ETH — эфириум")))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("ETH"), chosen)
    }

    @Test fun cancelChoosesNothingAndACodeNotInTheListChecksNone() {
        val list = open("XYZ")
        assertEquals("None is checked", -1, UiDialogs.chosen(list))
        assertTrue("«Отмена» closes the list", UiDialogs.negative(list).press())
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(list.isShowing)
        assertEquals(emptyList<String>(), chosen)
    }

    @Test fun inEnglishTheListIsInEnglish() {
        AppLanguage.use(true)
        val list = open("EUR")
        assertEquals("Display currency", UiDialogs.title(list))
        val rows = UiDialogs.items(list)
        assertEquals(listOf("USD — US Dollar", "BTC — bitcoin", "ETH — ethereum"), rows.take(3))
        assertEquals("EUR — Euro", rows[UiDialogs.chosen(list)])
        assertEquals("Cancel", UiDialogs.negative(list).text)
    }
}
