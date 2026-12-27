package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Before;
import org.junit.Test;
import org.junit.function.ThrowingRunnable;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The rules a record must meet, with the reason the user is shown: dates are refused for their form before
 * their day, other assets need a proper id, name, value and currency, and a sale or income needs a finite,
 * non-negative amount. PortfolioTest covers the rest of the rules; this pins the parts it left open. The reasons are
 * the app's texts (UserTexts), so the tests run with its resources, in Russian, the app's own language, unless a test
 * says otherwise (a test application starts in the language of Robolectric's en-US).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class LedgerRulesTest {
    private static final String DISPLAY_FORM = "Укажите дату: день, месяц и год.";
    private static final String ISO_FORM = "Укажите дату в формате ГГГГ-ММ-ДД.";
    private static final String NO_SUCH_DAY = "Укажите существующую календарную дату.";

    private static void refused(String reason, ThrowingRunnable action) {
        assertEquals(reason, assertThrows(IllegalArgumentException.class, action).getMessage());
    }

    private static String repeat(char c, int count) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < count; i++) text.append(c);
        return text.toString();
    }

    @Before public void russian() {
        AppLanguage.use(false);
    }

    @Test public void theReasonIsGivenInTheAppsLanguage() {
        AppLanguage.use(true);
        refused("Enter the date: day, month and year.", () -> Portfolio.parseDisplayDate("2025-02-01"));
        refused("Enter an existing calendar date.", () -> Portfolio.parseDisplayDate("31-04-2025"));
        refused("The balance of bitcoin would become negative. Check purchases, fees and adjustments.",
                () -> Portfolio.requireNonNegativeBalances(java.util.Collections.singletonList(
                        new Portfolio.Purchase("p1", "bitcoin", 1, 100, "2025-02-01")),
                        java.util.Collections.singletonList(new Portfolio.BalanceOperation(
                                "f1", "bitcoin", Portfolio.FEE, -2, "2025-02-02", ""))));
    }

    @Test public void aDayFirstDateIsRefusedForItsFormBeforeItsDay() {
        for (String typed : new String[]{null, "", "1-02-2025", "01-2-2025", "2025-02-01", "01-02-20255", "01.02.2025"})
            refused(DISPLAY_FORM, () -> Portfolio.parseDisplayDate(typed));
        refused(NO_SUCH_DAY, () -> Portfolio.parseDisplayDate("31-04-2025"));
        refused(NO_SUCH_DAY, () -> Portfolio.parseDisplayDate("01-01-0000"));
        assertEquals("2025-02-01", Portfolio.parseDisplayDate("01-02-2025"));
    }

    @Test public void aStoredDateIsRefusedForItsFormBeforeItsDay() {
        for (String stored : new String[]{null, "", "2025-2-01", "2025-02-1", "01-02-2025", "+12025-02-01", "20250201"})
            refused(ISO_FORM, () -> Portfolio.displayDate(stored));
        refused(NO_SUCH_DAY, () -> Portfolio.displayDate("2025-02-30"));
        refused(NO_SUCH_DAY, () -> Portfolio.displayDate("0000-01-01"));
        assertEquals("01-02-2025", Portfolio.displayDate("2025-02-01"));
        refused(ISO_FORM, () -> Portfolio.validate(new Portfolio.Purchase("p1", "bitcoin", 1, 100, "2025-2-1")));
        refused(ISO_FORM, () -> Portfolio.validate(new Portfolio.BalanceOperation(
                "f1", "bitcoin", Portfolio.FEE, -0.1, "2025-2-1", "")));
    }

    @Test public void anOtherAssetNeedsAProperId() {
        String reason = "Некорректный идентификатор актива.";
        refused(reason, () -> Portfolio.validate((Portfolio.OtherAsset) null));
        for (String id : new String[]{null, "", "bad/id", "bad id", "золото", repeat('a', 129)})
            refused(reason, () -> Portfolio.validate(new Portfolio.OtherAsset(id, "Gold", 1, "USD")));
        Portfolio.validate(new Portfolio.OtherAsset("Ab_9-z", "Gold", 1, "USD"));
        Portfolio.validate(new Portfolio.OtherAsset(repeat('a', 128), "Gold", 1, "USD"));
    }

    @Test public void anOtherAssetNeedsANameOfOneToAHundredCharacters() {
        String reason = "Название должно содержать от 1 до 100 символов.";
        for (String name : new String[]{null, "", "   ", repeat('x', 101)})
            refused(reason, () -> Portfolio.validate(new Portfolio.OtherAsset("o1", name, 1, "USD")));
        Portfolio.validate(new Portfolio.OtherAsset("o1", repeat('x', 100), 1, "USD"));
        Portfolio.validate(new Portfolio.OtherAsset("o1", "  " + repeat('x', 100) + "  ", 1, "USD"));
    }

    @Test public void anOtherAssetIsWorthAFiniteNonNegativeAmount() {
        String reason = "Стоимость должна быть неотрицательным числом.";
        for (double value : new double[]{-0.01, Double.NaN, Double.POSITIVE_INFINITY, 1.1e30})
            refused(reason, () -> Portfolio.validate(new Portfolio.OtherAsset("o1", "Gold", value, "USD")));
        Portfolio.validate(new Portfolio.OtherAsset("o1", "Gold", 0, "USD"));
        Portfolio.validate(new Portfolio.OtherAsset("o1", "Gold", 1e30, "USD"));
    }

    @Test public void anOtherAssetIsInDollarsEurosOrRoubles() {
        String reason = "Валюта: USD, EUR или RUB.";
        for (String currency : new String[]{null, "", "GBP", "usd", "BTC"})
            refused(reason, () -> Portfolio.validate(new Portfolio.OtherAsset("o1", "Gold", 1, currency)));
        for (String currency : new String[]{"USD", "EUR", "RUB"})
            Portfolio.validate(new Portfolio.OtherAsset("o1", "Gold", 1, currency));
    }

    @Test public void aSaleOrIncomeNeedsAFiniteNonNegativeAmount() {
        String reason = "Полученная сумма должна быть неотрицательной.";
        for (double amount : new double[]{-0.01, Double.NaN, Double.NEGATIVE_INFINITY, 1.1e30}) {
            refused(reason, () -> Portfolio.validate(
                    Portfolio.BalanceOperation.sale("s1", "bitcoin", 0.1, 50000, amount, "2025-01-01", "")));
            refused(reason, () -> Portfolio.validate(
                    Portfolio.BalanceOperation.income("i1", "bitcoin", 0.1, 50000, amount, "2025-01-01", "")));
        }
        Portfolio.validate(Portfolio.BalanceOperation.sale("s1", "bitcoin", 0.1, 50000, 0, "2025-01-01", ""));
        Portfolio.validate(Portfolio.BalanceOperation.sale("s1", "bitcoin", 0.1, 50000, 1e30, "2025-01-01", ""));
        Portfolio.validate(Portfolio.BalanceOperation.income("i1", "bitcoin", 0.1, 0, 0, "2025-01-01", ""));
    }
}
