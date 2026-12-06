package com.coinfolio.portfolio.data;

import com.coinfolio.portfolio.*;

import com.coinfolio.portfolio.domain.*;

import android.content.Context;
import android.content.SharedPreferences;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Private, device-local observations for one authenticated account. Never writes to cloud storage. */
public final class BalanceHistoryStore {
    private static final String KEY = "history";
    private static final int VERSION = 1;
    private static final int MAX_JSON_CHARS = 128_000;
    private static final String READ_WARNING = "Локальная история недоступна или повреждена. "
        + "Новые наблюдения не сохраняются; её можно очистить после подтверждения.";
    private static final String WRITE_ERROR = "Не удалось подтвердить сохранение локальной истории. "
        + "Новые наблюдения не сохранены; для восстановления можно подтвердить очистку истории.";
    private static final String INVALID_RECORD = "Не удалось сохранить некорректное наблюдение истории.";
    private static final Map<String, AccountState> ACCOUNT_STATES = new HashMap<>();

    private final SharedPreferences preferences;
    private final AccountState account;

    public static final class LoadResult {
        public final List<BalanceHistory.Record> records;
        /** Null only when the returned observations were read successfully. */
        public final String warning;

        private LoadResult(List<BalanceHistory.Record> records, String warning) {
            this.records = immutable(records);
            this.warning = warning;
        }
    }

    public static final class SaveResult {
        /** Previously verified observations on failure; newly verified observations on success. */
        public final List<BalanceHistory.Record> records;
        public final String error;
        public final boolean success;

        private SaveResult(List<BalanceHistory.Record> records, String error) {
            this.records = immutable(records);
            this.error = error;
            this.success = error == null;
        }
    }

    private static final class AccountState {
        // commit(false) may still change SharedPreferences' in-memory map. Keep that map from
        // becoming a successful load through this or another store instance in this process.
        public boolean writeUncertain;
        public List<BalanceHistory.Record> verified = Collections.emptyList();
    }

    public BalanceHistoryStore(Context context, String uid) {
        this("coinfolio_balance_history_v1_" + accountDigest(uid), context);
    }

    /** Independent local observations for one coin; total-portfolio history is unchanged. */
    public static BalanceHistoryStore forAsset(Context context, String uid, String coinId) {
        if (!Portfolio.validCoinId(coinId))
            throw new IllegalArgumentException("Для локальной истории требуется корректный актив.");
        String name = "coinfolio_asset_history_v1_" + accountDigest(uid) + "_" + digest(coinId);
        return new BalanceHistoryStore(name, context);
    }

    private BalanceHistoryStore(String namespace, Context context) {
        if (context == null)
            throw new IllegalArgumentException("Для локальной истории требуется активный аккаунт.");
        synchronized (ACCOUNT_STATES) {
            AccountState existing = ACCOUNT_STATES.get(namespace);
            if (existing == null) {
                existing = new AccountState();
                ACCOUNT_STATES.put(namespace, existing);
            }
            account = existing;
        }
        SharedPreferences opened;
        try {
            Context application = context.getApplicationContext();
            opened = (application == null ? context : application)
                .getSharedPreferences(namespace, Context.MODE_PRIVATE);
        } catch (RuntimeException unavailable) {
            opened = null;
        }
        preferences = opened;
    }

    private static String accountDigest(String uid) {
        if (uid == null || uid.trim().isEmpty())
            throw new IllegalArgumentException("Для локальной истории требуется активный аккаунт.");
        return digest(uid);
    }

    public synchronized LoadResult load() {
        synchronized (account) {
            return read();
        }
    }

    public synchronized SaveResult append(BalanceHistory.Record record) {
        synchronized (account) {
            LoadResult before = read();
            if (before.warning != null) return new SaveResult(before.records, before.warning);
            if (record == null) return new SaveResult(before.records, INVALID_RECORD);
            List<BalanceHistory.Record> next = new ArrayList<>(before.records);
            next.add(record);
            return write(BalanceHistory.normalize(next), before.records);
        }
    }

    /** Explicit recovery only: callers must obtain the user's confirmation before invoking this. */
    public synchronized SaveResult clear() {
        synchronized (account) {
            LoadResult before = read();
            return write(Collections.emptyList(), before.records);
        }
    }

    private LoadResult read() {
        if (account.writeUncertain) return new LoadResult(account.verified, WRITE_ERROR);
        try {
            if (preferences == null) return new LoadResult(Collections.emptyList(), READ_WARNING);
            String raw = preferences.getString(KEY, null);
            List<BalanceHistory.Record> records = raw == null
                ? Collections.emptyList() : new StrictReader(raw).read();
            account.verified = records;
            return new LoadResult(records, null);
        } catch (RuntimeException unreadable) {
            // Do not normalize/rewrite corrupt data, or disclose its contents through an error.
            return new LoadResult(Collections.emptyList(), READ_WARNING);
        }
    }

    private SaveResult write(List<BalanceHistory.Record> next, List<BalanceHistory.Record> before) {
        String encoded = encode(next);
        try {
            if (preferences != null && preferences.edit().putString(KEY, encoded).commit()) {
                String readback = preferences.getString(KEY, null);
                if (encoded.equals(readback)) {
                    // Parse the actual readback using the same strict contract as a subsequent load.
                    List<BalanceHistory.Record> verified = new StrictReader(readback).read();
                    account.verified = verified;
                    account.writeUncertain = false;
                    return new SaveResult(verified, null);
                }
            }
        } catch (RuntimeException unverified) {
            // A failed commit or failed readback can still leave an unverified in-memory value.
        }
        account.verified = immutable(before);
        account.writeUncertain = true;
        return new SaveResult(account.verified, WRITE_ERROR);
    }

    private static List<BalanceHistory.Record> immutable(List<BalanceHistory.Record> records) {
        return Collections.unmodifiableList(new ArrayList<>(records));
    }

    private static String digest(String uid) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(uid.getBytes(StandardCharsets.UTF_8));
            char[] hex = "0123456789abcdef".toCharArray();
            StringBuilder result = new StringBuilder(bytes.length * 2);
            for (byte item : bytes) {
                result.append(hex[(item & 0xff) >>> 4]);
                result.append(hex[item & 0x0f]);
            }
            return result.toString();
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("Локальная история временно недоступна.");
        }
    }

    private static String encode(List<BalanceHistory.Record> records) {
        StringBuilder json = new StringBuilder("{\"version\":").append(VERSION).append(",\"records\":[");
        for (int index = 0; index < records.size(); index++) {
            if (index > 0) json.append(',');
            BalanceHistory.Record record = records.get(index);
            json.append("{\"at\":").append(record.at)
                .append(",\"totalValue\":").append(Double.toString(record.totalValue))
                .append(",\"invested\":").append(Double.toString(record.invested));
            if(record.composition!=null)json.append(",\"composition\":\"").append(record.composition).append('"');
            json.append('}');
        }
        return json.append("]}").toString();
    }

    /** Strict JSON grammar and exact versioned schema; Android's coercing JSON getters are avoided. */
    private static final class StrictReader {
        private final String json;
        private int position;

        public StrictReader(String json) {
            if (json == null || json.length() > MAX_JSON_CHARS) throw invalid();
            this.json = json;
        }

        public List<BalanceHistory.Record> read() {
            expect('{');
            boolean versionSeen = false, recordsSeen = false;
            List<BalanceHistory.Record> records = null;
            if (take('}')) throw invalid();
            do {
                String key = key();
                expect(':');
                if ("version".equals(key) && !versionSeen) {
                    if (!Integer.toString(VERSION).equals(number())) throw invalid();
                    versionSeen = true;
                } else if ("records".equals(key) && !recordsSeen) {
                    records = records();
                    recordsSeen = true;
                } else throw invalid();
            } while (take(','));
            expect('}');
            whitespace();
            if (!versionSeen || !recordsSeen || position != json.length()) throw invalid();
            return BalanceHistory.normalize(records);
        }

        private List<BalanceHistory.Record> records() {
            expect('[');
            List<BalanceHistory.Record> result = new ArrayList<>();
            if (take(']')) return result;
            do {
                if (result.size() >= BalanceHistory.MAX_RECORDS) throw invalid();
                result.add(record());
            } while (take(','));
            expect(']');
            return result;
        }

        private BalanceHistory.Record record() {
            expect('{');
            Long at = null;
            Double totalValue = null, invested = null;
            String composition = null;
            if (take('}')) throw invalid();
            do {
                String key = key();
                expect(':');
                if ("at".equals(key) && at == null) {
                    String token = number();
                    if (token.indexOf('.') >= 0 || token.indexOf('e') >= 0 || token.indexOf('E') >= 0)
                        throw invalid();
                    at = Long.parseLong(token);
                } else if ("totalValue".equals(key) && totalValue == null) {
                    totalValue = amount();
                } else if ("invested".equals(key) && invested == null) {
                    invested = amount();
                } else if ("composition".equals(key) && composition == null) {
                    expect('"');
                    int start=position;
                    while(position<json.length() && json.charAt(position)!='"')position++;
                    if(position-start!=64 || position==json.length())throw invalid();
                    composition=json.substring(start,position++);
                } else throw invalid();
            } while (take(','));
            expect('}');
            if (at == null || totalValue == null || invested == null) throw invalid();
            return new BalanceHistory.Record(at, totalValue, invested, composition);
        }

        private double amount() {
            double value = Double.parseDouble(number());
            if (!Double.isFinite(value) || value < 0) throw invalid();
            return value;
        }

        private String number() {
            whitespace();
            int start = position;
            if (current('-')) position++;
            if (current('0')) {
                position++;
                if (digit()) throw invalid();
            } else {
                if (!digit() || current('0')) throw invalid();
                while (digit()) position++;
            }
            if (current('.')) {
                position++;
                if (!digit()) throw invalid();
                while (digit()) position++;
            }
            if (current('e') || current('E')) {
                position++;
                if (current('+') || current('-')) position++;
                if (!digit()) throw invalid();
                while (digit()) position++;
            }
            return json.substring(start, position);
        }

        private String key() {
            expect('"');
            StringBuilder key = new StringBuilder();
            while (position < json.length()) {
                char character = json.charAt(position++);
                if (character == '"') return key.toString();
                if (character < 0x20) throw invalid();
                if (character == '\\') {
                    if (position >= json.length()) throw invalid();
                    character = json.charAt(position++);
                    if (character == 'u') {
                        if (position + 4 > json.length()) throw invalid();
                        int decoded = 0;
                        for (int index = 0; index < 4; index++) {
                            char hex = json.charAt(position++);
                            int digit = hex >= '0' && hex <= '9' ? hex - '0'
                                : hex >= 'a' && hex <= 'f' ? hex - 'a' + 10
                                : hex >= 'A' && hex <= 'F' ? hex - 'A' + 10 : -1;
                            if (digit < 0) throw invalid();
                            decoded = decoded * 16 + digit;
                        }
                        character = (char) decoded;
                    } else if (character == 'b') character = '\b';
                    else if (character == 'f') character = '\f';
                    else if (character == 'n') character = '\n';
                    else if (character == 'r') character = '\r';
                    else if (character == 't') character = '\t';
                    else if (character != '"' && character != '\\' && character != '/') throw invalid();
                }
                key.append(character);
                if (key.length() > 32) throw invalid();
            }
            throw invalid();
        }

        private boolean digit() {
            return position < json.length() && json.charAt(position) >= '0' && json.charAt(position) <= '9';
        }
        private boolean current(char wanted) {
            return position < json.length() && json.charAt(position) == wanted;
        }
        private void expect(char wanted) {
            if (!take(wanted)) throw invalid();
        }
        private boolean take(char wanted) {
            whitespace();
            if (!current(wanted)) return false;
            position++;
            return true;
        }
        private void whitespace() {
            while (position < json.length()) {
                char character = json.charAt(position);
                if (character != ' ' && character != '\n' && character != '\r' && character != '\t') break;
                position++;
            }
        }
        private static IllegalArgumentException invalid() {
            return new IllegalArgumentException("Некорректный формат локальной истории.");
        }
    }
}
