package com.coinfolio.portfolio;

import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * The last fiat exchange rates (USD → EUR, RUB, …), kept on the device under «fiatRates» as a JSON
 * object, so amounts in another currency are shown before the first fresh answer arrives.
 */
final class FiatRates {
    static final String KEY = "fiatRates";

    private FiatRates() {}

    /** The saved rates, positive numbers only; null when nothing was saved or the value is damaged. */
    static Map<String, Double> load(SharedPreferences prefs) {
        String raw = prefs.getString(KEY, null);
        if (raw == null) return null;
        Map<String, Double> rates = new HashMap<>();
        try {
            JSONObject json = new JSONObject(raw);
            for (Iterator<String> it = json.keys(); it.hasNext(); ) {
                String code = it.next();
                double value = json.optDouble(code, Double.NaN);
                if (value > 0) rates.put(code, value);
            }
        } catch (JSONException damaged) {
            return null;
        }
        return rates;
    }

    static void save(SharedPreferences prefs, Map<String, Double> rates) {
        prefs.edit().putString(KEY, new JSONObject(rates).toString()).apply();
    }
}
