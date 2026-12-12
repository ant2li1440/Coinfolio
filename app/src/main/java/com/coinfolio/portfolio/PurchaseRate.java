package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.Dialog;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitLineText;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;

/**
 * The rate of a purchase paid in another currency, on the purchase form: it follows CoinGecko's rate of the currency
 * on the purchase date (DealRates), looked up when either changes, until it is typed over; the rate of a purchase
 * saved in that currency stays as saved. The line under it ([note]) says where the rate comes from, that it is being
 * looked up, or why there is none. Whether it follows is kept with the form; a rate followed is looked up again when
 * the form opens again after a recreation.
 */
final class PurchaseRate {
    /** Where the rate comes from, kept with the form: CoinGecko's, followed; typed over; saved with the purchase. */
    private static final String FOLLOWED = "followed", TYPED = "typed", SAVED = "saved";
    /** The digits of a rate filled in: six significant ones, as 1.08524 or 0.00667891. */
    private static final MathContext DIGITS = new MathContext(6);

    private final Activity activity;
    private final OperationForms.Host host;
    private final KitFieldState rate;
    private final String[] from;
    /** What the line under the rate says. */
    final KitLineText note = new KitLineText();
    /** The currency and the day of the rate asked for last: an answer for any other comes too late. */
    private String asked;
    /** True while the rate is filled in here, not typed. */
    private boolean filling;
    /** The form the rate is in: an answer that comes after it closed changes nothing. */
    private Dialog shownIn;

    /** The rate held by the field [rate] of [form]; [saved] when the purchase opened was saved with a rate. */
    PurchaseRate(Activity activity, OperationForms.Host host, FormMemory.Form form, KitFieldState rate,
            boolean saved) {
        this.activity = activity;
        this.host = host;
        this.rate = rate;
        from = form.words("rateFrom", 1);
        if (from[0] == null) from[0] = saved ? SAVED : FOLLOWED;
        rate.hear(typed -> {
            if (filling) return;
            from[0] = TYPED;
            asked = null;
            note.setText(Texts.get(activity, R.string.deal_rate_typed));
        });
    }

    /** The form [dialog] the rate is in. */
    void shownIn(Dialog dialog) {
        shownIn = dialog;
    }

    /**
     * The rate of [code] on the date typed in [date]: looked up while it follows CoinGecko's (once for each currency
     * and day), or the line says where it comes from. None is looked up for USD.
     */
    void update(String code, KitFieldState date) {
        if (PurchaseForm.USD.equals(code)) {
            asked = null;
            note.setText("");
            return;
        }
        if (!FOLLOWED.equals(from[0])) {
            note.setText(Texts.get(activity, TYPED.equals(from[0]) ? R.string.deal_rate_typed
                    : R.string.deal_rate_saved));
            return;
        }
        LocalDate day;
        try {
            day = LocalDate.parse(FormParts.date(date));
        } catch (IllegalArgumentException noDate) {
            asked = null;
            fill("");
            note.setText(Texts.get(activity, R.string.deal_rate_needs_date));
            return;
        }
        String key = code + " " + day;
        if (key.equals(asked)) return;
        asked = key;
        fill("");
        note.setText(Texts.get(activity, R.string.deal_rate_looking, code, Portfolio.displayDate(day.toString())));
        AppContainer.of(activity).getDealRates().rateIn(host.sessionScope(), code, day, (found, problem) -> {
            if (!key.equals(asked) || !FOLLOWED.equals(from[0]) || shownIn != null && !shownIn.isShowing()) return;
            if (found == null) {
                note.setText(problem == null || problem.trim().isEmpty()
                        ? Texts.get(activity, R.string.deal_rate_failed) : problem);
                return;
            }
            fill(digits(found.usd));
            note.setText(Texts.get(activity, R.string.deal_rate_found, Portfolio.displayDate(found.day.toString())));
        });
    }

    /** Follows CoinGecko's rate again from now on: [code]'s on the date typed in [date] (another currency chosen). */
    void follow(String code, KitFieldState date) {
        from[0] = FOLLOWED;
        asked = null;
        update(code, date);
    }

    private void fill(String text) {
        filling = true;
        try {
            rate.fill(text);
        } finally {
            filling = false;
        }
    }

    /** [usd] as the field shows it: six significant digits, no trailing zeros, no exponent. */
    static String digits(double usd) {
        return new BigDecimal(usd).round(DIGITS).stripTrailingZeros().toPlainString();
    }
}
