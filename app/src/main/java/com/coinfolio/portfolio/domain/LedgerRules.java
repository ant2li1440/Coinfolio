package com.coinfolio.portfolio.domain;

import static com.coinfolio.portfolio.domain.Portfolio.ADJUSTMENT;
import static com.coinfolio.portfolio.domain.Portfolio.FEE;
import static com.coinfolio.portfolio.domain.Portfolio.INCOME;
import static com.coinfolio.portfolio.domain.Portfolio.MAX_INPUT;
import static com.coinfolio.portfolio.domain.Portfolio.MAX_INVESTED;
import static com.coinfolio.portfolio.domain.Portfolio.SALE;
import static com.coinfolio.portfolio.domain.Portfolio.validCoinId;

import com.coinfolio.portfolio.domain.Portfolio.Asset;
import com.coinfolio.portfolio.domain.Portfolio.BalanceOperation;
import com.coinfolio.portfolio.domain.Portfolio.OtherAsset;
import com.coinfolio.portfolio.domain.Portfolio.Purchase;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Locale;

/**
 * The rules a record must meet before it is stored or counted: purchases, balance operations, other assets
 * and the description of an added coin. Each rule throws IllegalArgumentException with a reason the user can
 * read. Also the two date formats: ISO in storage, day-first on screen. Callers use them through Portfolio.
 */
final class LedgerRules {
    private LedgerRules() {}

    private static final DateTimeFormatter DISPLAY_DATE = DateTimeFormatter
        .ofPattern("dd-MM-uuuu", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);

    /** Validates the metadata chosen for a custom asset. */
    public static void validateAsset(Asset asset) {
        if (asset == null || !validCoinId(asset.id))
            throw new IllegalArgumentException("Укажите корректный идентификатор CoinGecko.");
        if (asset.name == null || asset.name.trim().isEmpty() || asset.name.trim().length() > 100)
            throw new IllegalArgumentException("Название актива должно содержать от 1 до 100 символов.");
        if (asset.symbol == null || asset.symbol.trim().isEmpty() || asset.symbol.trim().length() > 24)
            throw new IllegalArgumentException("Тикер актива должен содержать от 1 до 24 символов.");
    }

    /** Convert the stored ISO date to the day-first format shown in the app. */
    public static String displayDate(String iso) {
        return parseIsoDate(iso).format(DISPLAY_DATE);
    }

    /** Strictly converts day-first entry to the ISO date used in storage. */
    public static String parseDisplayDate(String displayed) {
        if (displayed == null || !displayed.matches("\\d{2}-\\d{2}-\\d{4}"))
            throw new IllegalArgumentException("Укажите дату в формате ДД-ММ-ГГГГ.");
        try {
            LocalDate date = LocalDate.parse(displayed, DISPLAY_DATE);
            if (date.getYear() < 1) throw new DateTimeParseException("Year", displayed, 6);
            return date.toString();
        } catch (DateTimeParseException error) {
            throw new IllegalArgumentException("Укажите существующую календарную дату.");
        }
    }

    private static LocalDate parseIsoDate(String iso) {
        if (iso == null || !iso.matches("\\d{4}-\\d{2}-\\d{2}"))
            throw new IllegalArgumentException("Укажите дату в формате ГГГГ-ММ-ДД.");
        try {
            LocalDate date = LocalDate.parse(iso);
            if (date.getYear() < 1) throw new DateTimeParseException("Year", iso, 0);
            return date;
        } catch (DateTimeParseException error) {
            throw new IllegalArgumentException("Укажите существующую календарную дату.");
        }
    }

    public static void validate(OtherAsset asset) {
        if (asset == null || asset.id == null || !asset.id.matches("[A-Za-z0-9_-]{1,128}"))
            throw new IllegalArgumentException("Некорректный идентификатор актива.");
        if (asset.name == null || asset.name.trim().isEmpty() || asset.name.trim().length() > 100)
            throw new IllegalArgumentException("Название должно содержать от 1 до 100 символов.");
        if (!Double.isFinite(asset.value) || asset.value < 0 || asset.value > MAX_INVESTED)
            throw new IllegalArgumentException("Стоимость должна быть неотрицательным числом.");
        if (!"USD".equals(asset.currency) && !"EUR".equals(asset.currency) && !"RUB".equals(asset.currency))
            throw new IllegalArgumentException("Валюта: USD, EUR или RUB.");
    }

    public static void validate(Purchase purchase) {
        if (purchase == null) throw new IllegalArgumentException("Покупка не указана.");
        if (!validCoinId(purchase.coin))
            throw new IllegalArgumentException("Укажите корректный идентификатор CoinGecko.");
        if (!Double.isFinite(purchase.quantity) || purchase.quantity <= 0 || purchase.quantity > MAX_INPUT)
            throw new IllegalArgumentException("Количество должно быть больше нуля и не превышать 10¹⁵.");
        if (!Double.isFinite(purchase.price) || purchase.price < 0 || purchase.price > MAX_INPUT)
            throw new IllegalArgumentException("Цена должна быть неотрицательной и не превышать 10¹⁵ USD.");
        if (!Double.isFinite(purchase.quantity * purchase.price))
            throw new IllegalArgumentException("Сумма покупки слишком велика.");
        if (!Double.isFinite(purchase.invested) || purchase.invested < 0 || purchase.invested > MAX_INVESTED)
            throw new IllegalArgumentException("Вложенная сумма должна быть неотрицательной и не превышать 10³⁰ USD.");
        final LocalDate date = parseIsoDate(purchase.date);
        if (date.isAfter(LocalDate.now()))
            throw new IllegalArgumentException("Дата покупки должна быть не позднее сегодняшнего дня.");
    }

    public static void validate(BalanceOperation operation) {
        if (operation == null) throw new IllegalArgumentException("Операция с балансом не указана.");
        if (!validCoinId(operation.coin))
            throw new IllegalArgumentException("Укажите корректный идентификатор CoinGecko.");
        if (!FEE.equals(operation.type) && !ADJUSTMENT.equals(operation.type) && !SALE.equals(operation.type)
                && !INCOME.equals(operation.type))
            throw new IllegalArgumentException(
                    "Укажите тип операции: комиссия, корректировка, продажа или начисление.");
        if (!Double.isFinite(operation.quantity) || operation.quantity == 0
                || Math.abs(operation.quantity) > MAX_INPUT)
            throw new IllegalArgumentException(
                    "Количество операции должно быть ненулевым и не превышать 10¹⁵ по модулю.");
        if (FEE.equals(operation.type) && operation.quantity >= 0)
            throw new IllegalArgumentException("Количество списанной комиссии должно быть отрицательным.");
        if (operation.isIncome() && operation.quantity <= 0)
            throw new IllegalArgumentException("Количество начисленных монет должно быть больше нуля.");
        if (operation.isPriced()) {
            if (operation.isSale() && operation.quantity >= 0)
                throw new IllegalArgumentException("Количество проданных монет должно быть больше нуля.");
            if (!Double.isFinite(operation.price) || operation.price < 0 || operation.price > MAX_INPUT)
                throw new IllegalArgumentException("Цена продажи должна быть неотрицательной и не превышать 10¹⁵ USD.");
            if (!Double.isFinite(operation.proceeds) || operation.proceeds < 0 || operation.proceeds > MAX_INVESTED)
                throw new IllegalArgumentException("Полученная сумма должна быть неотрицательной.");
        } else if (!Double.isNaN(operation.price) || !Double.isNaN(operation.proceeds)) {
            throw new IllegalArgumentException("Цена и сумма указываются только для продажи или начисления.");
        }
        if (operation.note == null || operation.note.length() > 500)
            throw new IllegalArgumentException("Примечание должно содержать не более 500 символов.");
        final LocalDate date = parseIsoDate(operation.date);
        if (date.isAfter(LocalDate.now()))
            throw new IllegalArgumentException("Дата операции должна быть не позднее сегодняшнего дня.");
    }
}
