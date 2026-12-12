package com.coinfolio.portfolio;

import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.Map;

/**
 * The currency amounts are shown in: the saved exchange rates from USD, the choice of currency,
 * and a redraw when fresh rates change what a valuation page shows.
 */
final class DisplayCurrency {
    private final MainActivity a;

    DisplayCurrency(MainActivity a) {
        this.a = a;
    }

    /** Reads the last saved rates, so amounts open in the chosen currency before the network answers. */
    void load(SharedPreferences preferences) {
        Map<String, Double> rates = FiatRates.load(preferences);
        if (rates != null) Formats.setRates(rates);
    }

    /** The page on display shows values that depend on the rates. */
    boolean displaysValuation() {
        String section = a.nav.selectedSection;
        return !"settings".equals(section) && !"purchases".equals(section);
    }

    void saveFiatRates(Map<String, Double> rates) {
        boolean changed = !rates.equals(Formats.getRates());
        Formats.setRates(new HashMap<>(rates));
        FiatRates.save(a.getPreferences(MainActivity.MODE_PRIVATE), rates);
        if (changed && !"USD".equals(Formats.getCurrency()) && displaysValuation()
                && !a.pages.analyticsPage().refreshInPlace()) a.render();
    }

    /** Opens the list of the display currencies; the one tapped becomes the display currency. */
    void choose() {
        DisplayCurrencies.choose(a.dialogs().question(), a, Formats.getCurrency(), this::setDisplayCurrency);
    }

    void setDisplayCurrency(String code) {
        a.models.settings().setCurrency(code);
        a.records.forgetAnalytics();
        if (Formats.rate() == null) a.toast(Texts.get(a, R.string.currency_rate_not_loaded, code));
        a.render();
    }
}
