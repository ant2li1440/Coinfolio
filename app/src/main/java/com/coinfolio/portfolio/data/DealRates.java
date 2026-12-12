package com.coinfolio.portfolio.data;

import com.coinfolio.portfolio.R;
import com.coinfolio.portfolio.domain.UserTexts;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Locale;

/**
 * USD for one unit of the currency a purchase was paid in, on the purchase date, for the purchase form to fill in
 * (the user may correct it). It comes from CoinGecko's record of bitcoin that day: bitcoin's price in USD over its
 * price in that currency. When there is none, there is no rate: the form asks for it instead of guessing.
 */
public final class DealRates {
    /** How many days back CoinGecko's free history reaches, today included; it refuses an earlier day. */
    static final int COINGECKO_DAYS = 365;

    private DealRates() {}

    /** A rate: [usd] for one unit of the currency, as CoinGecko recorded it on [day] at 00:00 UTC. */
    public static final class Rate {
        public final double usd;
        public final LocalDate day;
        public final PriceSource source;

        /** Public for the fakes of the tests outside this package, which answer with a rate of their own. */
        public Rate(double usd, LocalDate day, PriceSource source) {
            this.usd = usd;
            this.day = day;
            this.source = source;
        }
    }

    /** The rate of [currency] (a code of Deal.CURRENCIES) on [day]. Blocks: call it off the UI thread. */
    public static Rate on(String currency, LocalDate day) throws IOException {
        LocalDate asked = coinGeckoDay(day, LocalDate.now(ZoneOffset.UTC));
        return new Rate(parse(CoinGeckoClient.bitcoinOn(asked), currency), asked, PriceSource.COINGECKO);
    }

    /**
     * The day to ask CoinGecko for a purchase on [day] when it is [today] in UTC. A day after today, as a purchase
     * made this morning east of UTC can be, gets today's rate, the latest there is; one beyond the free history gets
     * none.
     */
    static LocalDate coinGeckoDay(LocalDate day, LocalDate today) throws IOException {
        if (day.isAfter(today)) return today;
        if (day.isBefore(today.minusDays(COINGECKO_DAYS - 1))) {
            throw new IOException(UserTexts.get(R.string.deal_rate_too_old));
        }
        return day;
    }

    /** USD for one unit of [currency] from CoinGecko's record of bitcoin [raw]; no network is performed here. */
    static double parse(String raw, String currency) throws IOException {
        JSONObject prices;
        try {
            JSONObject market = new JSONObject(raw).optJSONObject("market_data");
            prices = market == null ? null : market.optJSONObject("current_price");
        } catch (JSONException invalid) {
            throw new IOException(UserTexts.get(R.string.coingecko_invalid_data), invalid);
        }
        String code = currency.toLowerCase(Locale.ROOT);
        if (prices == null || !prices.has("usd") || !prices.has(code)) {
            throw new IOException(UserTexts.get(R.string.deal_rate_unknown, currency));
        }
        double rate = prices.optDouble("usd", Double.NaN) / prices.optDouble(code, Double.NaN);
        if (!Double.isFinite(rate) || rate <= 0) throw new IOException(UserTexts.get(R.string.coingecko_invalid_data));
        return rate;
    }
}
