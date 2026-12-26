package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.Dialog;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitLineText;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.function.Consumer;

/**
 * The price of the coin received, on the swap form, and the line under it ([note]), which says where the price comes
 * from. While neither the price nor the coins received are typed, the price follows the day of the swap ([follow]):
 * today's is the coin's quote, when the portfolio has one; any other day's is the close of that day, looked up once
 * for each coin and day (DayPriceSearch). A price typed stays ([typed]); with the coins received typed, the price is
 * the deal's own, its value over them ([ofDeal]).
 */
final class SwapPrice {
    /** The digits of a price filled in: six significant ones, as 18.7023 or 0.00667891. */
    private static final MathContext DIGITS = new MathContext(6);
    /** The decimal places of the coins received the form works out: a satoshi's. */
    private static final int COIN_PLACES = 8;

    private final Activity activity;
    private final OperationForms.Host host;
    /** What the line under the price says. */
    final KitLineText note = new KitLineText();
    /** The coin and the day of the price asked for last: an answer for any other comes too late. */
    private String asked;
    /** The form the price is in: an answer that comes after it closed changes nothing. */
    private Dialog shownIn;

    SwapPrice(Activity activity, OperationForms.Host host) {
        this.activity = activity;
        this.host = host;
        note.setText(Texts.get(activity, R.string.swap_price_needs_coin));
    }

    /** The form [dialog] the price is in. */
    void shownIn(Dialog dialog) {
        shownIn = dialog;
    }

    /** No coin is chosen yet: there is no price to look up. */
    void needsCoin() {
        asked = null;
        note.setText(Texts.get(activity, R.string.swap_price_needs_coin));
    }

    /** The price is typed: it follows nothing. */
    void typed() {
        asked = null;
        note.setText(Texts.get(activity, R.string.swap_price_typed));
    }

    /** The coins received are typed: the price is the deal's value over them. */
    void ofDeal() {
        asked = null;
        note.setText(Texts.get(activity, R.string.swap_price_of_deal));
    }

    /**
     * The price of [coin] on the day typed in [date], given to [found] as the field shows it ("" while there is
     * none): at once when it is today's quote, else when the source answers. A coin and day asked for already are not
     * asked for again.
     */
    void follow(Portfolio.Asset coin, KitFieldState date, Consumer<String> found) {
        LocalDate day;
        try {
            day = LocalDate.parse(FormParts.date(date));
        } catch (IllegalArgumentException noDate) {
            asked = null;
            note.setText(Texts.get(activity, R.string.swap_price_needs_date));
            found.accept("");
            return;
        }
        String key = coin.id + " " + day;
        if (key.equals(asked)) return;
        asked = key;
        Double quote = day.isBefore(LocalDate.now()) ? null : host.quote(coin.id);
        if (quote != null && quote > 0 && Double.isFinite(quote)) {
            note.setText(Texts.get(activity, R.string.swap_price_now, coin.symbol));
            found.accept(digits(quote));
            return;
        }
        String shown = Portfolio.displayDate(day.toString());
        note.setText(Texts.get(activity, R.string.swap_price_looking, coin.symbol, shown));
        found.accept("");
        AppContainer.of(activity).getDayPrices().priceIn(host.sessionScope(), coin.id, day, price -> {
            if (!key.equals(asked) || shownIn != null && !shownIn.isShowing()) return;
            if (price == null) {
                note.setText(Texts.get(activity, R.string.swap_price_failed, coin.symbol, shown));
                return;
            }
            note.setText(Texts.get(activity, R.string.swap_price_found, coin.symbol,
                    Portfolio.displayDate(price.day.toString())));
            found.accept(digits(price.usd));
        });
    }

    /** The number typed in [field]; NaN when it is none. */
    static double number(KitFieldState field) {
        try {
            return FormParts.number(field);
        } catch (IllegalArgumentException none) {
            return Double.NaN;
        }
    }

    /** [usd] as the price's field shows it: six significant digits, no trailing zeros, no exponent; "" for none. */
    static String digits(double usd) {
        if (!(usd > 0) || !Double.isFinite(usd)) return "";
        return new BigDecimal(usd).round(DIGITS).stripTrailingZeros().toPlainString();
    }

    /** The coins a deal worth [value] gives at [price], as the field shows them; "" when either is missing. */
    static String coins(double value, double price) {
        double coins = value / price;
        if (!(value >= 0) || !(price > 0) || !Double.isFinite(coins)) return "";
        return new BigDecimal(coins).setScale(COIN_PLACES, RoundingMode.HALF_UP).stripTrailingZeros()
                .toPlainString();
    }
}
