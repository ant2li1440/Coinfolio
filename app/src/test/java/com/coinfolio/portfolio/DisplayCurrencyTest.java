package com.coinfolio.portfolio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import com.google.firebase.FirebaseApp;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

/** Exchange rates are saved and read back, and the pages that show values and amounts are told apart. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "w393dp-h852dp-xxhdpi")
public class DisplayCurrencyTest {
    private ActivityController<MainActivity> controller;
    private MainActivity activity;
    private String currencyBefore;
    private Map<String, Double> ratesBefore;

    @Before public void start() {
        if (FirebaseApp.getApps(RuntimeEnvironment.getApplication()).isEmpty())
            FirebaseApp.initializeApp(RuntimeEnvironment.getApplication());
        AppLanguage.use(false);
        AuroraTheme.setMode(RuntimeEnvironment.getApplication(), "light");
        OfflineQuotes.install(RuntimeEnvironment.getApplication());
        currencyBefore = Formats.getCurrency();
        ratesBefore = Formats.getRates();
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        activity = controller.get();
    }

    @After public void stop() {
        controller.pause().stop().destroy();
        Formats.setCurrency(currencyBefore);
        Formats.setRates(ratesBefore);
    }

    @Test public void savedRatesAreReadBack() {
        Map<String, Double> rates = new HashMap<>();
        rates.put("EUR", 0.92);
        rates.put("RUB", 81.5);

        activity.currency.saveFiatRates(rates);
        Formats.setRates(Collections.emptyMap());
        activity.currency.load(activity.getPreferences(Context.MODE_PRIVATE));

        assertEquals(rates, Formats.getRates());
    }

    @Test public void onlyPagesWithValuesNeedNewRates() {
        activity.nav.selectedSection = "portfolio";
        assertTrue(activity.currency.displaysValuation());
        activity.nav.selectedSection = "analytics";
        assertTrue(activity.currency.displaysValuation());
        activity.nav.selectedSection = "settings";
        assertFalse(activity.currency.displaysValuation());
        activity.nav.selectedSection = "purchases";
        assertFalse(activity.currency.displaysValuation());
    }

    /** Other rates change the amounts of every page but the settings: the purchases table too, at its days' rates. */
    @Test public void everyPageButTheSettingsIsDrawnAgainForOtherRates() {
        for (String section : new String[] {"portfolio", "analytics", "insights", "history", "purchases"}) {
            activity.nav.selectedSection = section;
            assertTrue(section, activity.currency.displaysAmounts());
        }
        activity.nav.selectedSection = "settings";
        assertFalse(activity.currency.displaysAmounts());
    }
}
