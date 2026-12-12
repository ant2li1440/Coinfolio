package com.coinfolio.portfolio;

import android.content.Context;
import android.os.LocaleList;
import android.telephony.TelephonyManager;

import com.coinfolio.portfolio.domain.Deal;

import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Locale;

/**
 * The currency of the country the phone is in, to offer it near the top of the lists of currencies: the country of
 * its SIM card, else the region the phone is set to (its first language's country). Only a currency a purchase can be
 * paid in (Deal.CURRENCIES) is offered: none for a country of USD, or of a currency CoinGecko does not quote. Nothing
 * is asked of the user and no permission is needed: the SIM card's country is read without one.
 */
final class LocalCurrency {
    private LocalCurrency() {}

    /** The local currency of the phone [context] runs on, or null (see the class). */
    static String of(Context context) {
        TelephonyManager phone = context.getSystemService(TelephonyManager.class);
        String sim = phone == null ? null : phone.getSimCountryIso();
        LocaleList languages = LocaleList.getDefault();
        String region = languages.isEmpty() ? null : languages.get(0).getCountry();
        return of(sim, region);
    }

    /**
     * The currency of the country of the SIM card [sim] (ISO 3166 letters, as TelephonyManager gives them), or of
     * [region] for a phone without a SIM card (no country), or null. A SIM card of a country of USD offers none.
     */
    static String of(String sim, String region) {
        return ofCountry(sim != null && sim.length() == 2 ? sim : region);
    }

    /** The currency a purchase can be paid in of [country] (two letters, in either case), or null. */
    static String ofCountry(String country) {
        if (country == null || country.length() != 2) return null;
        Currency currency;
        try {
            currency = Currency.getInstance(new Locale("", country.toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException unknown) {
            return null;
        }
        String code = currency == null ? null : currency.getCurrencyCode();
        return Deal.CURRENCIES.contains(code) ? code : null;
    }

    /**
     * [codes] with [local] moved to just after the first [first] of them; as they are when it is null, not in them or
     * among the first already.
     */
    static List<String> offered(List<String> codes, int first, String local) {
        List<String> offered = new ArrayList<>(codes);
        if (offered.indexOf(local) < first) return offered;
        offered.remove(local);
        offered.add(first, local);
        return offered;
    }
}
