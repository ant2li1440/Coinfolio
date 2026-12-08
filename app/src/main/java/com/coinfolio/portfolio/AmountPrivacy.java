package com.coinfolio.portfolio;

import android.content.SharedPreferences;
import android.view.View;

import com.coinfolio.portfolio.ui.kit.EyeLook;
import com.coinfolio.portfolio.ui.kit.HeadingEye;
import com.coinfolio.portfolio.ui.kit.Eyes;

/**
 * The eye that hides every amount: whether amounts are hidden, how a hidden amount reads,
 * and the refusals of actions that would show them. The choice is kept in the activity's
 * preferences under «balancesHidden».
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
        return balancesHidden ? "Проверьте данные портфеля. Подробности доступны после показа сумм." : message;
    }

    /** True when amounts are shown; otherwise asks to show them first. */
    boolean requireRevealed() {
        if (!balancesHidden) return true;
        a.toast("Сначала покажите суммы.");
        return false;
    }

    /** The eye that shows or hides every amount; [compact] for the home header. */
    View eyeButton(boolean compact) {
        return Eyes.eyeView(a, new EyeLook(balancesHidden, compact, a.kit.accent), a.motion::enabled, this::toggle);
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
        a.render();
    }
}
