package com.coinfolio.portfolio.data;

import com.coinfolio.portfolio.R;
import com.coinfolio.portfolio.domain.Deal;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.UserTexts;

import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;

import java.util.HashMap;
import java.util.Map;

/**
 * The Firestore document format of users/{uid}/purchases, assets, balanceOperations and otherAssets:
 * the fields each write stores and how a stored document is read and checked. Changing a field
 * here changes the saved data of every user, so CloudDocumentsContractTest pins each one (other
 * assets: CloudWritesTest and CloudListenersTest).
 */
final class CloudDocuments {
    private CloudDocuments() {}

    static boolean validId(String id) {
        return id != null && id.matches("[A-Za-z0-9_-]{1,128}");
    }

    static void validate(Portfolio.Purchase purchase) {
        if (purchase == null || !validId(purchase.id)) {
            throw new IllegalArgumentException(UserTexts.get(R.string.invalid_purchase_id));
        }
        Portfolio.validate(purchase);
    }

    static void validate(Portfolio.BalanceOperation operation) {
        if (operation == null || !validId(operation.id)) {
            throw new IllegalArgumentException(UserTexts.get(R.string.invalid_operation_id));
        }
        Portfolio.validate(operation);
    }

    /**
     * A purchase in USD stores its price and amount. One paid in another currency stores the deal instead and
     * no price or invested, so versions that know only USD skip it rather than count its amounts as dollars.
     */
    static Map<String, Object> fields(Portfolio.Purchase purchase) {
        Map<String, Object> result = new HashMap<>();
        result.put("coin", purchase.coin);
        result.put("quantity", purchase.quantity);
        result.put("date", purchase.date);
        Deal deal = purchase.deal;
        if (deal == null) {
            result.put("price", purchase.price);
            result.put("invested", purchase.invested);
        } else {
            result.put("currency", deal.currency);
            result.put("dealPrice", deal.price);
            result.put("dealAmount", deal.amount);
            result.put("usdRate", deal.usdRate);
        }
        result.put("updatedAt", FieldValue.serverTimestamp());
        return result;
    }

    static Portfolio.Purchase parse(DocumentSnapshot document) {
        if (document.contains("currency")) return parseDeal(document);
        Object coin = document.get("coin");
        Object quantity = document.get("quantity");
        Object price = document.get("price");
        Object date = document.get("date");
        if (!(coin instanceof String) || !(quantity instanceof Number)
                || !(price instanceof Number) || !(date instanceof String)) {
            throw new IllegalArgumentException(UserTexts.get(R.string.invalid_record));
        }
        // An absent amount is a v1.0 record. A present null/string/invalid
        // number is corrupt data and must not silently become a derived amount.
        double amount = ((Number) quantity).doubleValue() * ((Number) price).doubleValue();
        if (document.contains("invested")) {
            Object invested = document.get("invested");
            if (!(invested instanceof Number)) {
                throw new IllegalArgumentException(UserTexts.get(R.string.invalid_purchase_amount));
            }
            amount = ((Number) invested).doubleValue();
        }
        Portfolio.Purchase purchase = new Portfolio.Purchase(document.getId(), (String) coin,
                ((Number) quantity).doubleValue(), ((Number) price).doubleValue(), (String) date,
                amount);
        validate(purchase);
        return purchase;
    }

    /** A purchase paid in another currency: its own fields only; one with a USD price or amount too is malformed. */
    private static Portfolio.Purchase parseDeal(DocumentSnapshot document) {
        Object coin = document.get("coin");
        Object quantity = document.get("quantity");
        Object date = document.get("date");
        Object currency = document.get("currency");
        Object price = document.get("dealPrice");
        Object amount = document.get("dealAmount");
        Object rate = document.get("usdRate");
        boolean typed = coin instanceof String && quantity instanceof Number && date instanceof String
                && currency instanceof String && price instanceof Number && amount instanceof Number
                && rate instanceof Number;
        if (!typed || document.contains("price") || document.contains("invested")) {
            throw new IllegalArgumentException(UserTexts.get(R.string.invalid_record));
        }
        Deal deal = new Deal((String) currency, ((Number) price).doubleValue(), ((Number) amount).doubleValue(),
                ((Number) rate).doubleValue());
        Portfolio.Purchase purchase = new Portfolio.Purchase(document.getId(), (String) coin,
                ((Number) quantity).doubleValue(), (String) date, deal);
        validate(purchase);
        return purchase;
    }

    static Map<String, Object> assetFields(Portfolio.Asset asset) {
        Map<String, Object> result = new HashMap<>();
        result.put("name", asset.name);
        result.put("symbol", asset.symbol);
        result.put("updatedAt", FieldValue.serverTimestamp());
        return result;
    }

    static Portfolio.Asset parseAsset(DocumentSnapshot document) {
        Object name = document.get("name");
        Object symbol = document.get("symbol");
        if (!(name instanceof String) || !(symbol instanceof String)) {
            throw new IllegalArgumentException(UserTexts.get(R.string.invalid_asset_description));
        }
        Portfolio.Asset asset = new Portfolio.Asset(document.getId(), (String) symbol,
                (String) name, "◈");
        Portfolio.validateAsset(asset);
        return asset;
    }

    /** users/{uid}/otherAssets: the name without the spaces around it, the value and its currency. */
    static Map<String, Object> otherAssetFields(Portfolio.OtherAsset asset) {
        Map<String, Object> result = new HashMap<>();
        result.put("name", asset.name.trim());
        result.put("value", asset.value);
        result.put("currency", asset.currency);
        result.put("updatedAt", FieldValue.serverTimestamp());
        return result;
    }

    static Portfolio.OtherAsset parseOtherAsset(DocumentSnapshot document) {
        Object name = document.get("name");
        Object value = document.get("value");
        Object currency = document.get("currency");
        if (!(name instanceof String) || !(value instanceof Number) || !(currency instanceof String)) {
            throw new IllegalArgumentException(UserTexts.get(R.string.invalid_other_asset));
        }
        Portfolio.OtherAsset asset = new Portfolio.OtherAsset(document.getId(), (String) name,
                ((Number) value).doubleValue(), (String) currency);
        Portfolio.validate(asset);
        return asset;
    }

    static Map<String, Object> balanceOperationFields(Portfolio.BalanceOperation operation) {
        Map<String, Object> result = new HashMap<>();
        result.put("coin", operation.coin);
        result.put("type", operation.type);
        result.put("quantity", operation.quantity);
        result.put("date", operation.date);
        result.put("note", operation.note);
        if (operation.isPriced()) {
            result.put("price", operation.price);
            result.put("proceeds", operation.proceeds);
        }
        result.put("updatedAt", FieldValue.serverTimestamp());
        return result;
    }

    static Portfolio.BalanceOperation parseBalanceOperation(DocumentSnapshot document) {
        Object coin = document.get("coin");
        Object type = document.get("type");
        Object quantity = document.get("quantity");
        Object date = document.get("date");
        Object note = document.get("note");
        if (!(coin instanceof String) || !(type instanceof String)
                || !(quantity instanceof Number) || !(date instanceof String)
                || !(note instanceof String)) {
            throw new IllegalArgumentException(UserTexts.get(R.string.invalid_operation));
        }
        double price = Double.NaN, proceeds = Double.NaN;
        if (Portfolio.SALE.equals(type) || Portfolio.INCOME.equals(type)) {
            Object rawPrice = document.get("price"), rawProceeds = document.get("proceeds");
            if (!(rawPrice instanceof Number) || !(rawProceeds instanceof Number))
                throw new IllegalArgumentException(UserTexts.get(R.string.invalid_sale));
            price = ((Number) rawPrice).doubleValue();
            proceeds = ((Number) rawProceeds).doubleValue();
        }
        Portfolio.BalanceOperation operation = new Portfolio.BalanceOperation(document.getId(),
                (String) coin, (String) type, ((Number) quantity).doubleValue(),
                (String) date, (String) note, price, proceeds);
        validate(operation);
        return operation;
    }
}
