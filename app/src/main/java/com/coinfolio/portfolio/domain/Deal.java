package com.coinfolio.portfolio.domain;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * A purchase paid in a currency other than USD, as the user made it: the currency, the price of one coin and the
 * amount paid in that currency, and [usdRate], USD for one unit of the currency on the purchase date. The ledger
 * counts such a purchase in USD, at that rate, so every calculation stays in USD as before.
 */
public final class Deal {
    /** The most USD one unit of a currency may be worth: well above any currency today, BTC included. */
    public static final double MAX_USD_RATE = 1e6;

    /**
     * The currencies a purchase may be paid in besides USD, by code: those CoinGecko quotes bitcoin in, so their
     * rate on a purchase date can be looked up (DealRates). A stored deal in any other valid code still reads.
     */
    public static final List<String> CURRENCIES = Collections.unmodifiableList(Arrays.asList(
            "AED", "ARS", "AUD", "BDT", "BHD", "BMD", "BRL", "CAD", "CHF", "CLP", "CNY", "CZK", "DKK", "EUR", "GBP",
            "GEL", "HKD", "HUF", "IDR", "ILS", "INR", "JPY", "KRW", "KWD", "LKR", "MMK", "MXN", "MYR", "NGN", "NOK",
            "NZD", "PHP", "PKR", "PLN", "RUB", "SAR", "SEK", "SGD", "THB", "TRY", "TWD", "UAH", "VND", "ZAR"));

    public final String currency;
    public final double price;
    public final double amount;
    public final double usdRate;

    public Deal(String currency, double price, double amount, double usdRate) {
        this.currency = currency;
        this.price = price;
        this.amount = amount;
        this.usdRate = usdRate;
    }

    /** The price of one coin in USD. */
    public double usdPrice() { return price * usdRate; }

    /** The amount paid in USD. */
    public double usdAmount() { return amount * usdRate; }

    /** Whether [code] may name a deal's currency: three capital letters, not USD (a purchase in USD has no deal). */
    public static boolean validCurrency(String code) {
        return code != null && code.matches("[A-Z]{3}") && !"USD".equals(code);
    }
}
