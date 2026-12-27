package com.coinfolio.portfolio;

import android.content.SharedPreferences;

import com.coinfolio.portfolio.domain.DisplayLedger;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/**
 * The currency amounts are shown in: the saved exchange rates from USD, the choice of currency, the
 * rates of past days for amounts at the rates of their days, and a redraw when fresh rates change what
 * a valuation page shows.
 */
final class DisplayCurrency {
    private final MainActivity a;
    private final DisplayRates dayRates;

    DisplayCurrency(MainActivity a) {
        this.a = a;
        dayRates = new DisplayRates(() -> AppContainer.of(a).getFxHistory(), SerialWork.io(), this::ratesChanged);
    }

    /** The display currency today, for the records as the pages count them (DisplayLedger). */
    DisplayLedger.Display display() {
        return dayRates.display(LocalDate.now());
    }

    /** Changes each time other rates of past days come, so that what was counted with the earlier ones is not kept. */
    int dayRatesRevision() {
        return dayRates.getRevision();
    }

    /**
     * Brings the rates of past days up to date for the records the open portfolio counts (its own and what its
     * exchanges add), when they are not.
     */
    void refreshDayRates() {
        dayRates.refresh(a, a.records.firstDay(), LocalDate.now());
    }

    /** Reads the last saved rates, so amounts open in the chosen currency before the network answers. */
    void load(SharedPreferences preferences) {
        Map<String, Double> rates = FiatRates.load(preferences);
        if (rates != null) Formats.setRates(rates);
    }

    /** The page on display shows values that depend on the prices. */
    boolean displaysValuation() {
        String section = a.nav.selectedSection;
        return !"settings".equals(section) && !"purchases".equals(section);
    }

    /**
     * The page on display shows amounts in the display currency, which other rates change: every page but the
     * settings, the purchases table too (each purchase at the rate of its day).
     */
    boolean displaysAmounts() {
        return !"settings".equals(a.nav.selectedSection);
    }

    void saveFiatRates(Map<String, Double> rates) {
        boolean changed = !rates.equals(Formats.getRates());
        Formats.setRates(new HashMap<>(rates));
        FiatRates.save(a.getPreferences(MainActivity.MODE_PRIVATE), rates);
        refreshDayRates();
        if (!changed || "USD".equals(Formats.getCurrency())) return;
        a.records.forgetShown();
        redrawValuation();
    }

    /** Other rates of past days came: the records are counted again and a page with amounts redrawn. */
    private void ratesChanged() {
        a.records.forgetShown();
        redrawValuation();
    }

    /** The page on display shows the new amounts: drawn again, or in place when it has no chart to count again. */
    private void redrawValuation() {
        if (!displaysAmounts()) return;
        if (a.services.history().inView() || !a.pages.analyticsPage().refreshInPlace()) a.render();
    }

    /** Opens the list of the display currencies; the one tapped becomes the display currency. */
    void choose() {
        DisplayCurrencies.choose(a.dialogs().question(), a, Formats.getCurrency(), this::setDisplayCurrency);
    }

    void setDisplayCurrency(String code) {
        a.models.settings().setCurrency(code);
        a.records.forgetAnalytics();
        a.records.forgetShown();
        refreshDayRates();
        if (Formats.rate() == null) a.toast(Texts.get(a, R.string.currency_rate_not_loaded, code));
        a.render();
    }
}
