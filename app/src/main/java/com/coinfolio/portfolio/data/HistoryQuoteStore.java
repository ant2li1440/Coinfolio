package com.coinfolio.portfolio.data;

import com.coinfolio.portfolio.*;

import com.coinfolio.portfolio.domain.*;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

/** Account-scoped cache of market prices. This database contains no ledger or authentication data. */
public final class HistoryQuoteStore extends SQLiteOpenHelper implements AutomaticHistory.Store {
    private final String account;
    private String attemptKey;
    private Map<Long, Long> attemptDates;

    public HistoryQuoteStore(Context context, String account) {
        super(context, "aurora-history-quotes.db", null, 3);
        this.account = account;
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE quote(account TEXT, coin TEXT, hourly INTEGER, at INTEGER, usd REAL NOT NULL,"
                + " source INTEGER, PRIMARY KEY(account,coin,hourly,at))");
        db.execSQL("CREATE TABLE attempt(account TEXT, coin TEXT, hourly INTEGER, source INTEGER, at INTEGER,"
                + " retry INTEGER, PRIMARY KEY(account,coin,hourly,source,at))");
        db.execSQL("CREATE TABLE cooldown(source INTEGER PRIMARY KEY, until INTEGER)");
        db.execSQL("CREATE TABLE migration(account TEXT PRIMARY KEY)");
        createObservations(db);
        addComposition(db);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int old, int next) {
        if(old<2){
            createObservations(db);
            // Version 1 marked timeouts as missing candles. Re-evaluate only these receipts.
            db.execSQL("UPDATE attempt SET retry=0");
        }
        if(old<3)addComposition(db);
    }

    private static void addComposition(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE observation ADD COLUMN composition TEXT");
    }

    private static void createObservations(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE observation(account TEXT NOT NULL, scope TEXT NOT NULL, bucket INTEGER NOT NULL,"
                + " at INTEGER NOT NULL, value REAL NOT NULL, invested REAL NOT NULL,"
                + " PRIMARY KEY(account,scope,bucket))");
    }

    public void saveObservation(String coin, BalanceHistory.Record record) {
        String scope=coin==null?"":coin;
        SQLiteDatabase db=getWritableDatabase();
        long bucket=record.at/900_000L;
        ContentValues fields=new ContentValues();
        fields.put("account",account);fields.put("scope",scope);fields.put("bucket",bucket);
        fields.put("at",record.at);fields.put("value",record.totalValue);fields.put("invested",record.invested);
        fields.put("composition",record.composition);
        db.beginTransaction();
        try {
            int updated=db.update("observation",fields,"account=? AND scope=? AND bucket=? AND at<=?",
                    new String[]{account,scope,Long.toString(bucket),Long.toString(record.at)});
            if(updated==0)db.insertWithOnConflict("observation",null,fields,SQLiteDatabase.CONFLICT_IGNORE);
            db.delete("observation","account=? AND scope=? AND at<?",
                    new String[]{account,scope,Long.toString(record.at-7*86_400_000L)});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }

    public List<BalanceHistory.Record> observations(String coin,long from) {
        List<BalanceHistory.Record> result=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT at,value,invested,composition FROM observation"
                    + " WHERE account=? AND scope=? AND at>=? ORDER BY at",
                new String[]{account,coin==null?"":coin,Long.toString(from)})){
            while (c.moveToNext()) {
                result.add(new BalanceHistory.Record(c.getLong(0), c.getDouble(1), c.getDouble(2), c.getString(3)));
            }
        }
        return result;
    }

    public void clearObservations(String coin) {
        getWritableDatabase().delete("observation","account=? AND scope=?",new String[]{account,coin==null?"":coin});
    }

    public void importPrevious(Context context) {
        SQLiteDatabase db = getWritableDatabase();
        try (Cursor c = db.rawQuery("SELECT 1 FROM migration WHERE account=?", new String[]{account})) {
            if (c.moveToFirst()) return;
        }
        db.beginTransaction();
        try {
            for (String provider : new String[]{"coinbase", "coingecko"}) {
                try {
                    HistoricalQuoteCache cache = new HistoricalQuoteCache(context.getCacheDir(), account, provider);
                    Map<String, Map<String, Double>> previous = cache.read().prices;
                    int source = "coinbase".equals(provider) ? AutomaticHistory.COINBASE : AutomaticHistory.GECKO;
                    previous.forEach((coin, days) -> days.forEach((date, price) ->
                            quote(db, coin, false, source, java.time.LocalDate.parse(date).toEpochDay()*86400, price)));
                } catch (java.io.IOException unavailable) { /* A missing legacy cache can be rebuilt. */ }
            }
            ContentValues migrated = new ContentValues();
            migrated.put("account", account);
            db.insertOrThrow("migration", null, migrated);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    @Override public Map<Long, Double> quotes(String coin, boolean hourly, long from, long to) {
        Map<Long, Double> result = new LinkedHashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT at,usd FROM quote WHERE account=? AND coin=? AND hourly=? AND at BETWEEN ? AND ? ORDER BY at",
                new String[]{account, coin, hourly?"1":"0", Long.toString(from), Long.toString(to)})) {
            while(c.moveToNext()) result.put(c.getLong(0), c.getDouble(1));
        }
        return result;
    }

    @Override public boolean attempted(String coin, boolean hourly, int source, long point, long now) {
        String key = coin + "/" + hourly + "/" + source;
        if (!key.equals(attemptKey)) {
            attemptDates = new LinkedHashMap<>();
            try (Cursor c = getReadableDatabase().rawQuery(
                    "SELECT at,retry FROM attempt WHERE account=? AND coin=? AND hourly=? AND source=? AND retry>?",
                    new String[]{account,coin,hourly?"1":"0",Integer.toString(source),Long.toString(now)})) {
                while(c.moveToNext()) attemptDates.put(c.getLong(0), c.getLong(1));
            }
            attemptKey = key;
        }
        return attemptDates.getOrDefault(point,0L) > now;
    }

    @Override public void save(AutomaticHistory.Page page, Map<Long, Double> points, long retryAt) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (long at=page.from; at<=page.through; at+=page.step) {
                Double price = points.get(at);
                if (price != null && Double.isFinite(price) && price > 0)
                    quote(db, page.coin, page.hourly, page.source, at, price);
                else {
                    ContentValues row = keys(page.coin, page.hourly, page.source, at);
                    row.put("retry", retryAt);
                    db.insertWithOnConflict("attempt", null, row, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
            attemptKey = null;
        }
    }

    private void quote(SQLiteDatabase db, String coin, boolean hourly, int source, long at, double price) {
        ContentValues row = keys(coin,hourly,source,at);
        row.put("usd",price);
        db.insertWithOnConflict("quote", null,row,SQLiteDatabase.CONFLICT_IGNORE);
    }

    private ContentValues keys(String coin, boolean hourly, int source, long at) {
        ContentValues row = new ContentValues();
        row.put("account",account);
        row.put("coin",coin);
        row.put("hourly",hourly?1:0);
        row.put("source",source);
        row.put("at",at);
        return row;
    }

    public void pruneHourly(long now) {
        String[] cutoff = {account, Long.toString(now / 1000 - 7*86400)};
        getWritableDatabase().delete("quote","account=? AND hourly=1 AND at<?",cutoff);
        getWritableDatabase().delete("attempt","account=? AND hourly=1 AND at<?",cutoff);
    }

    @Override public long pauseUntil(int source) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT until FROM cooldown WHERE source=?",
                new String[]{Integer.toString(source)})) {
            return c.moveToFirst() ? c.getLong(0) : 0;
        }
    }

    @Override public void pause(int source, long until) {
        ContentValues row = new ContentValues();
        row.put("source",source);
        row.put("until",Math.max(until,pauseUntil(source)));
        getWritableDatabase().insertWithOnConflict("cooldown", null,row,SQLiteDatabase.CONFLICT_REPLACE);
    }
}
