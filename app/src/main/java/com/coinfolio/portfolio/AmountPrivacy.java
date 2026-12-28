package com.coinfolio.portfolio;

import android.content.SharedPreferences;

import com.coinfolio.portfolio.ui.kit.EyeLook;
import com.coinfolio.portfolio.ui.kit.HeadingEye;

/**
 * The eye that hides every amount: whether amounts are hidden, and the percents with them (percentsHidden: the
 * user's choice in «Внешний вид», «Глаз»), how a hidden amount reads, and the refusals of actions that would
 * show them. The choice is kept in the activity's preferences under «balancesHidden»; the home-screen widget follows
 * it at once.
 */
final class AmountPrivacy {
    private static final String PRIVATE_VALUE = "••••";
    private static final String KEY = "balancesHidden";

    private final MainActivity a;
    boolean balancesHidden = false;

    AmountPrivacy(MainActivity a) {
        this.a = a;
    }

    /** Reads the saved choice; called once while the activity is created. */
    void load(SharedPreferences preferences) {
        balancesHidden = preferences.getBoolean(KEY, false);
    }

    /** Whether percents are hidden too: with the amounts, unless the eye is set to leave them («Внешний вид», «Глаз»). */
    boolean percentsHidden() {
        return balancesHidden && !AppContainer.of(a).getSettings().eyeKeepsPercents();
    }

    String money(double value) {
        return balancesHidden ? PRIVATE_VALUE : Formats.money(value);
    }

    String unitPrice(Double quote) {
        if (balancesHidden) return PRIVATE_VALUE;
        return Formats.unitPrice(quote);
    }

    String quantity(double n) {
        if (balancesHidden) return PRIVATE_VALUE;
        return Formats.quantity(n);
    }

    /** An error message, or a neutral one while amounts are hidden. */
    String privateMessage(String message) {
        return balancesHidden ? Texts.get(a, R.string.check_portfolio_data) : message;
    }

    /** True when amounts are shown; otherwise asks to show them first. */
    boolean requireRevealed() {
        if (!balancesHidden) return true;
        a.toast(Texts.get(a, R.string.show_amounts_first));
        return false;
    }

    /** The smaller eye beside the portfolio's value on the home page (HomeBalanceBlock). */
    HeadingEye homeEye() {
        return new HeadingEye(new EyeLook(balancesHidden, true, a.kit.accent), this::toggle);
    }

    /** The eye of a page's heading. */
    HeadingEye headingEye() {
        return new HeadingEye(new EyeLook(balancesHidden, false, a.kit.accent), this::toggle);
    }

    private void toggle() {
        a.motion.settle();
        a.pages.homeSummary().forgetAmount();
        balancesHidden = !balancesHidden;
        if (balancesHidden) {
            a.services.history().cancelDownload();
            a.dialogs().dismissAll();
        }
        a.getPreferences(MainActivity.MODE_PRIVATE).edit().putBoolean(KEY, balancesHidden).apply();
        DailySummary.setHidden(a, balancesHidden);
        a.render();
    }
}
