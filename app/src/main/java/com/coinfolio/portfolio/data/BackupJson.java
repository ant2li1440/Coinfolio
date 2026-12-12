package com.coinfolio.portfolio.data;

import com.coinfolio.portfolio.*;

import com.coinfolio.portfolio.domain.*;

import org.json.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.io.IOException;

/**
 * The backup file, shared with automatic backups. Files of versions 1–5 import. An export is version 4, or version 5
 * when a purchase was paid in another currency: such a purchase is written with its deal and no USD price or amount,
 * as in Firestore, and versions that know only USD refuse the whole file rather than miss it.
 */
public final class BackupJson {
    public final List<Portfolio.Purchase> purchases;
    public final List<Portfolio.Asset> assets;
    public final List<Portfolio.BalanceOperation> operations;
    public BackupJson(Collection<Portfolio.Purchase> purchases, Collection<Portfolio.Asset> assets,
               Collection<Portfolio.BalanceOperation> operations) {
        this.purchases = new ArrayList<>(purchases);
        this.assets = new ArrayList<>(assets);
        this.operations = new ArrayList<>(operations);
    }

    public JSONObject encode(String savedAt) throws JSONException {
        JSONObject root = new JSONObject();
        boolean deals = false;
        for (Portfolio.Purchase purchase : purchases) deals |= purchase.deal != null;
        root.put("version", deals ? 5 : 4);
        root.put("savedAt", savedAt);
        JSONArray records = new JSONArray();
        for (Portfolio.Purchase purchase : purchases) {
            JSONObject row = new JSONObject();
            row.put("id", purchase.id);
            row.put("coin", purchase.coin);
            row.put("quantity", purchase.quantity);
            row.put("date", purchase.date);
            Deal deal = purchase.deal;
            if (deal == null) {
                row.put("price", purchase.price);
                row.put("invested", purchase.invested);
            } else {
                row.put("currency", deal.currency);
                row.put("dealPrice", deal.price);
                row.put("dealAmount", deal.amount);
                row.put("usdRate", deal.usdRate);
            }
            records.put(row);
        }
        root.put("purchases", records);
        JSONArray definitions = new JSONArray();
        for (Portfolio.Asset asset : assets) {
            JSONObject row = new JSONObject();
            row.put("id", asset.id);
            row.put("name", asset.name);
            row.put("symbol", asset.symbol);
            definitions.put(row);
        }
        root.put("assets", definitions);
        JSONArray adjustments = new JSONArray();
        for (Portfolio.BalanceOperation operation : operations) {
            JSONObject row = new JSONObject();
            row.put("id", operation.id);
            row.put("coin", operation.coin);
            row.put("type", operation.type);
            row.put("quantity", operation.quantity);
            row.put("date", operation.date);
            row.put("note", operation.note);
            if (operation.isPriced()) {
                row.put("price", operation.price);
                row.put("proceeds", operation.proceeds);
            }
            adjustments.put(row);
        }
        root.put("balanceOperations", adjustments);
        return root;
    }

    public static BackupJson decode(String raw) throws IOException, JSONException {
        JSONObject root = new JSONObject(raw);
        double versionNumber = jsonNumber(root, "version");
        if (versionNumber != 1 && versionNumber != 2 && versionNumber != 3 && versionNumber != 4
                && versionNumber != 5) {
            throw new IOException(UserTexts.get(R.string.backup_version_unsupported));
        }
        int version = (int) versionNumber;
        if (version < 3 && root.has("balanceOperations") && root.getJSONArray("balanceOperations").length() > 0) {
            throw new IOException(UserTexts.get(R.string.backup_fees_need_v3));
        }
        String fileIdentity = UUID.nameUUIDFromBytes(raw.getBytes(StandardCharsets.UTF_8)).toString();

        JSONArray records = root.getJSONArray("purchases");
        List<Portfolio.Purchase> imported = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < records.length(); i++) {
            JSONObject r = records.getJSONObject(i);
            String id = importId(r, fileIdentity, "purchase", i);
            if (!ids.add(id)) throw new IOException(UserTexts.get(R.string.backup_repeats_purchase_ids));
            if (version >= 5 && r.has("currency")) {
                imported.add(dealPurchase(r, id));
                continue;
            }
            double q = jsonNumber(r, "quantity"), price = jsonNumber(r, "price");
            if (version >= 2 && !r.has("invested")) throw new IOException(UserTexts.get(R.string.backup_no_invested));
            // Arguments are read left to right: coin, date, then invested, as before.
            Portfolio.Purchase purchase = new Portfolio.Purchase(id, jsonString(r, "coin"), q, price, jsonDate(r),
                r.has("invested") ? jsonNumber(r, "invested") : q * price);
            Portfolio.validate(purchase);
            imported.add(purchase);
        }

        LinkedHashMap<String, Portfolio.Asset> defs = new LinkedHashMap<>();
        JSONArray assets = version >= 2 || root.has("assets") ? root.getJSONArray("assets") : null;
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject r = assets.getJSONObject(i);
                Portfolio.Asset a =
                    new Portfolio.Asset(jsonString(r, "id"), jsonString(r, "symbol"), jsonString(r, "name"), "◈");
                Portfolio.validateAsset(a);
                if (defs.put(a.id, a) != null) throw new IOException(UserTexts.get(R.string.backup_repeats_coins));
            }
        }
        List<Portfolio.Asset> importedAssets = new ArrayList<>(defs.values());

        List<Portfolio.BalanceOperation> importedOperations = new ArrayList<>();
        Set<String> operationIds = new HashSet<>();
        JSONArray operations = version >= 3 ? root.getJSONArray("balanceOperations") : null;
        if (operations != null) {
            for (int i = 0; i < operations.length(); i++) {
                JSONObject r = operations.getJSONObject(i);
                String id = importId(r, fileIdentity, "balance", i);
                if (!operationIds.add(id)) {
                    throw new IOException(UserTexts.get(R.string.backup_repeats_operation_ids));
                }
                String type = jsonString(r, "type");
                boolean sale = Portfolio.SALE.equals(type) || Portfolio.INCOME.equals(type);
                if (sale && version < 4) throw new IOException(UserTexts.get(R.string.backup_sales_need_v4));
                Portfolio.BalanceOperation o = new Portfolio.BalanceOperation(id, jsonString(r, "coin"), type,
                    jsonNumber(r, "quantity"), jsonDate(r), jsonString(r, "note"),
                    sale ? jsonNumber(r, "price") : Double.NaN, sale ? jsonNumber(r, "proceeds") : Double.NaN);
                Portfolio.validate(o);
                importedOperations.add(o);
            }
        }
        return new BackupJson(imported, importedAssets, importedOperations);
    }

    /** A purchase paid in another currency (version 5): its deal, and no USD price or amount beside it. */
    private static Portfolio.Purchase dealPurchase(JSONObject r, String id) throws IOException, JSONException {
        if (r.has("price") || r.has("invested")) throw new IOException(UserTexts.get(R.string.backup_deal_with_usd));
        double quantity = jsonNumber(r, "quantity");
        String coin = jsonString(r, "coin");
        String date = jsonDate(r);
        Deal deal = new Deal(jsonString(r, "currency"), jsonNumber(r, "dealPrice"), jsonNumber(r, "dealAmount"),
            jsonNumber(r, "usdRate"));
        Portfolio.Purchase purchase = new Portfolio.Purchase(id, coin, quantity, date, deal);
        Portfolio.validate(purchase);
        return purchase;
    }

    private static String jsonString(JSONObject row, String key) throws JSONException {
        Object value = row.get(key);
        if (!(value instanceof String)) throw new JSONException(UserTexts.get(R.string.backup_field_not_string, key));
        return (String) value;
    }

    private static double jsonNumber(JSONObject row, String key) throws JSONException {
        Object value = row.get(key);
        if (!(value instanceof Number)) throw new JSONException(UserTexts.get(R.string.backup_field_not_number, key));
        return ((Number) value).doubleValue();
    }

    /** "date", or the older "dateISO"; a file with both must agree. */
    private static String jsonDate(JSONObject row) throws JSONException {
        String date = row.has("date") ? jsonString(row, "date") : jsonString(row, "dateISO");
        if (row.has("dateISO") && !date.equals(jsonString(row, "dateISO"))) {
            throw new JSONException(UserTexts.get(R.string.backup_date_ambiguous));
        }
        return date;
    }

    /** A safe id from the file is kept; otherwise one is derived from the file's content and the row. */
    private static String importId(JSONObject row, String fileIdentity, String kind, int index) throws JSONException {
        String source = row.has("id") ? jsonString(row, "id") : null;
        if (source != null && source.matches("[A-Za-z0-9_-]{1,128}")) return source;
        String seed = fileIdentity + ":" + kind + ":" + (source == null ? "row:" + index : "id:" + source);
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8)).toString();
    }
}
