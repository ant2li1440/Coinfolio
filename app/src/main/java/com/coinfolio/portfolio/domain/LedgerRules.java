package com.coinfolio.portfolio.domain;

import static com.coinfolio.portfolio.domain.Portfolio.ADJUSTMENT;
import static com.coinfolio.portfolio.domain.Portfolio.FEE;
import static com.coinfolio.portfolio.domain.Portfolio.INCOME;
import static com.coinfolio.portfolio.domain.Portfolio.MAX_INPUT;
import static com.coinfolio.portfolio.domain.Portfolio.MAX_INVESTED;
import static com.coinfolio.portfolio.domain.Portfolio.SALE;
import static com.coinfolio.portfolio.domain.Portfolio.validCoinId;

import com.coinfolio.portfolio.R;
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
            throw new IllegalArgumentException(UserTexts.get(R.string.invalid_coingecko_id));
        if (asset.name == null || asset.name.trim().isEmpty() || asset.name.trim().length() > 100)
            throw new IllegalArgumentException(UserTexts.get(R.string.asset_name_length));
        if (asset.symbol == null || asset.symbol.trim().isEmpty() || asset.symbol.trim().length() > 24)
            throw new IllegalArgumentException(UserTexts.get(R.string.asset_ticker_length));
    }

    /** Convert the stored ISO date to the day-first format shown in the app. */
    public static String displayDate(String iso) {
        return parseIsoDate(iso).format(DISPLAY_DATE);
    }

    /** Strictly converts day-first entry to the ISO date used in storage. */
    public static String parseDisplayDate(String displayed) {
        if (displayed == null || !displayed.matches("\\d{2}-\\d{2}-\\d{4}"))
            throw new IllegalArgumentException(UserTexts.get(R.string.date_form_display));
        try {
            LocalDate date = LocalDate.parse(displayed, DISPLAY_DATE);
            if (date.getYear() < 1) throw new DateTimeParseException("Year", displayed, 6);
            return date.toString();
        } catch (DateTimeParseException error) {
            throw new IllegalArgumentException(UserTexts.get(R.string.date_no_such_day));
        }
    }

    private static LocalDate parseIsoDate(String iso) {
        if (iso == null || !iso.matches("\\d{4}-\\d{2}-\\d{2}"))
            throw new IllegalArgumentException(UserTexts.get(R.string.date_form_iso));
        try {
            LocalDate date = LocalDate.parse(iso);
            if (date.getYear() < 1) throw new DateTimeParseException("Year", iso, 0);
            return date;
        } catch (DateTimeParseException error) {
            throw new IllegalArgumentException(UserTexts.get(R.string.date_no_such_day));
        }
    }

    public static void validate(OtherAsset asset) {
        if (asset == null || asset.id == null || !asset.id.matches("[A-Za-z0-9_-]{1,128}"))
            throw new IllegalArgumentException(UserTexts.get(R.string.invalid_asset_id));
        if (asset.name == null || asset.name.trim().isEmpty() || asset.name.trim().length() > 100)
            throw new IllegalArgumentException(UserTexts.get(R.string.name_length));
        if (!Double.isFinite(asset.value) || asset.value < 0 || asset.value > MAX_INVESTED)
            throw new IllegalArgumentException(UserTexts.get(R.string.value_not_negative));
        if (!"USD".equals(asset.currency) && !"EUR".equals(asset.currency) && !"RUB".equals(asset.currency))
            throw new IllegalArgumentException(UserTexts.get(R.string.currency_choice));
    }

    public static void validate(Purchase purchase) {
        if (purchase == null) throw new IllegalArgumentException(UserTexts.get(R.string.no_purchase));
        if (!validCoinId(purchase.coin))
            throw new IllegalArgumentException(UserTexts.get(R.string.invalid_coingecko_id));
        if (!Double.isFinite(purchase.quantity) || purchase.quantity <= 0 || purchase.quantity > MAX_INPUT)
            throw new IllegalArgumentException(UserTexts.get(R.string.quantity_range));
        // The deal first: its own figures say better what is wrong than the USD ones worked out from them.
        if (purchase.deal != null) validate(purchase.deal);
        if (!Double.isFinite(purchase.price) || purchase.price < 0 || purchase.price > MAX_INPUT)
            throw new IllegalArgumentException(UserTexts.get(R.string.price_range));
        if (!Double.isFinite(purchase.quantity * purchase.price))
            throw new IllegalArgumentException(UserTexts.get(R.string.purchase_too_large));
        if (!Double.isFinite(purchase.invested) || purchase.invested < 0 || purchase.invested > MAX_INVESTED)
            throw new IllegalArgumentException(UserTexts.get(R.string.invested_range));
        final LocalDate date = parseIsoDate(purchase.date);
        if (date.isAfter(LocalDate.now()))
            throw new IllegalArgumentException(UserTexts.get(R.string.purchase_date_future));
    }

    /** The currency, price, amount and rate of a purchase paid in another currency. */
    static void validate(Deal deal) {
        if (!Deal.validCurrency(deal.currency))
            throw new IllegalArgumentException(UserTexts.get(R.string.deal_currency_invalid));
        if (!Double.isFinite(deal.price) || deal.price < 0 || deal.price > MAX_INPUT)
            throw new IllegalArgumentException(UserTexts.get(R.string.deal_price_range));
        if (!Double.isFinite(deal.amount) || deal.amount < 0 || deal.amount > MAX_INVESTED)
            throw new IllegalArgumentException(UserTexts.get(R.string.deal_amount_range));
        if (!Double.isFinite(deal.usdRate) || deal.usdRate <= 0 || deal.usdRate > Deal.MAX_USD_RATE)
            throw new IllegalArgumentException(UserTexts.get(R.string.deal_rate_range));
    }

    public static void validate(BalanceOperation operation) {
        if (operation == null) throw new IllegalArgumentException(UserTexts.get(R.string.no_operation));
        if (!validCoinId(operation.coin))
            throw new IllegalArgumentException(UserTexts.get(R.string.invalid_coingecko_id));
        if (!FEE.equals(operation.type) && !ADJUSTMENT.equals(operation.type) && !SALE.equals(operation.type)
                && !INCOME.equals(operation.type))
            throw new IllegalArgumentException(
                    UserTexts.get(R.string.operation_type_choice));
        if (!Double.isFinite(operation.quantity) || operation.quantity == 0
                || Math.abs(operation.quantity) > MAX_INPUT)
            throw new IllegalArgumentException(
                    UserTexts.get(R.string.operation_quantity_range));
        if (FEE.equals(operation.type) && operation.quantity >= 0)
            throw new IllegalArgumentException(UserTexts.get(R.string.fee_negative));
        if (operation.isIncome() && operation.quantity <= 0)
            throw new IllegalArgumentException(UserTexts.get(R.string.income_positive));
        if (operation.isPriced()) {
            if (operation.isSale() && operation.quantity >= 0)
                throw new IllegalArgumentException(UserTexts.get(R.string.sold_above_zero));
            if (!Double.isFinite(operation.price) || operation.price < 0 || operation.price > MAX_INPUT)
                throw new IllegalArgumentException(UserTexts.get(R.string.sale_price_range));
            if (!Double.isFinite(operation.proceeds) || operation.proceeds < 0 || operation.proceeds > MAX_INVESTED)
                throw new IllegalArgumentException(UserTexts.get(R.string.received_not_negative));
        } else if (!Double.isNaN(operation.price) || !Double.isNaN(operation.proceeds)) {
            throw new IllegalArgumentException(UserTexts.get(R.string.price_only_for_sale));
        }
        if (operation.note == null || operation.note.length() > 500)
            throw new IllegalArgumentException(UserTexts.get(R.string.note_length));
        final LocalDate date = parseIsoDate(operation.date);
        if (date.isAfter(LocalDate.now()))
            throw new IllegalArgumentException(UserTexts.get(R.string.operation_date_future));
    }
}
