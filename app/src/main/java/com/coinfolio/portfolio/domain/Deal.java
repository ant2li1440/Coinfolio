package com.coinfolio.portfolio.domain;

/**
 * A purchase paid in a currency other than USD, as the user made it: the currency, the price of one coin and the
 * amount paid in that currency, and [usdRate], USD for one unit of the currency on the purchase date. The ledger
 * counts such a purchase in USD, at that rate, so every calculation stays in USD as before.
 */
public final class Deal {
    /** The most USD one unit of a currency may be worth: well above any currency today, BTC included. */
    public static final double MAX_USD_RATE = 1e6;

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
