package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.*;

import com.coinfolio.portfolio.domain.*;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Source;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public final class Upgrade210Test {
    private static final String UID = "ci-aurora-upgrade-209-210";
    private static final long QUOTE_DAY = LocalDate.of(2021, 10, 30).toEpochDay() * 86400;
    private static final long SAVED_AT = 1770000000000L;
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    /**
     * Runs on the installed baseline (2.0.9) and writes data with that version's own code.
     * Its classes may sit in other packages than this test's sources, so they are reached
     * by name: the test links against any app version.
     */
    @Test public void writeOnBaseline() throws Exception {
        checkVersion("2.0.9", 22);
        Object purchase = make("Portfolio$Purchase", "test-buy", "bitcoin", .25, 40000.0, "2026-01-10", 10100.0);
        Object fee = make("Portfolio$BalanceOperation", "test-fee", "bitcoin", "fee", -.01, "2026-01-11", "");
        Object backups = make("LocalBackups", context, UID);
        call(backups, "stageIfChanged", make("BackupJson", Collections.singletonList(purchase),
                Collections.emptyList(), Collections.singletonList(fee)));
        call(backups, "archive");
        Object record = make("BalanceHistory$Record", SAVED_AT, 10400.0, 10100.0);
        Object appended = call(make("BalanceHistoryStore", context, UID), "append", record);
        assertTrue((Boolean) field(appended, "success"));
        AutoCloseable cache = (AutoCloseable) make("HistoryQuoteStore", context, field(backups, "account"));
        try {
            java.lang.reflect.Field source = appClass("AutomaticHistory").getDeclaredField("COINBASE");
            source.setAccessible(true);  // package-private in 2.0.9
            Object coinbase = source.get(null);
            Object page = make("AutomaticHistory$Page", "bitcoin", false, coinbase, QUOTE_DAY, QUOTE_DAY);
            call(cache, "save", page, Collections.singletonMap(QUOTE_DAY, 62470.5), 0L);
            call(cache, "saveObservation", null, record);
        } finally {
            cache.close();
        }
        AuroraTheme.setMode(context, "dark");
        assertTrue(settings().edit().putBoolean("autoMarketPrices",false).putInt("priceMinutes",30)
                .putBoolean(AuroraMotion.PREFERENCE,false).commit());
        verifyLocalPurchase(true);
    }

    // ------------------------------------------------------------------ reflection on the installed app

    private static final String[] PACKAGES = {"com.coinfolio.portfolio.", "com.coinfolio.portfolio.domain.",
            "com.coinfolio.portfolio.data."};

    private static Class<?> appClass(String name) throws ClassNotFoundException {
        for (String pkg : PACKAGES) {
            try { return Class.forName(pkg + name); } catch (ClassNotFoundException next) { /* try the next package */ }
        }
        throw new ClassNotFoundException(name);
    }

    private static boolean fits(Class<?>[] types, Object[] args) {
        if (types.length != args.length) return false;
        for (int i = 0; i < types.length; i++) {
            Class<?> t = types[i];
            if (args[i] == null) { if (t.isPrimitive()) return false; continue; }
            if (t.isPrimitive()) t = t == double.class ? Double.class : t == long.class ? Long.class
                    : t == int.class ? Integer.class : t == boolean.class ? Boolean.class : t;
            if (!t.isInstance(args[i])) return false;
        }
        return true;
    }

    private static Object make(String name, Object... args) throws Exception {
        for (java.lang.reflect.Constructor<?> c : appClass(name).getDeclaredConstructors())
            if (fits(c.getParameterTypes(), args)) { c.setAccessible(true); return c.newInstance(args); }
        throw new NoSuchMethodException(name + " constructor");
    }

    private static Object call(Object target, String method, Object... args) throws Exception {
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass())
            for (java.lang.reflect.Method m : c.getDeclaredMethods())
                if (m.getName().equals(method) && fits(m.getParameterTypes(), args)) {
                    m.setAccessible(true);
                    return m.invoke(target, args);
                }
        throw new NoSuchMethodException(method);
    }

    private static Object field(Object target, String name) throws Exception {
        java.lang.reflect.Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    @Test public void readAfterUpdate() throws Exception {
        checkVersion("3.2.2", 35);
        assertEquals("dark", AuroraTheme.getMode(context));
        assertFalse(settings().getBoolean("autoMarketPrices", true));
        assertEquals(30, settings().getInt("priceMinutes", 0));
        assertFalse(settings().getBoolean(AuroraMotion.PREFERENCE,true));
        verifyLocalPurchase(false);
        LocalBackups backups = new LocalBackups(context, UID);
        assertEquals(1, backups.versions().length);
        backups.verify(backups.versions()[0]);
        BackupJson saved = BackupJson.decode(new String(Files.readAllBytes(backups.versions()[0].toPath()), StandardCharsets.UTF_8));
        assertEquals("test-buy", saved.purchases.get(0).id);
        assertEquals(10100, saved.purchases.get(0).invested, 0);
        assertEquals("test-fee", saved.operations.get(0).id);
        assertEquals(.24, Portfolio.holdings(saved.purchases, saved.operations).get(0).quantity, 1e-12);
        BalanceHistoryStore history=new BalanceHistoryStore(context,UID);
        assertEquals(10400,history.load().records.get(0).totalValue,0);
        assertNull(history.load().records.get(0).composition);
        String proof=BalanceHistory.composition(Portfolio.holdings(saved.purchases,saved.operations));
        var next=new BalanceHistory.Record(SAVED_AT+86_400_000,10500,10100,proof);
        assertTrue(history.append(next).success);
        var days=new BalanceHistoryStore(context,UID).load().records;
        assertEquals(2,days.size());
        assertNull(days.get(0).composition);
        assertEquals(proof,days.get(1).composition);
        try (HistoryQuoteStore cache = new HistoryQuoteStore(context, backups.account)) {
            assertEquals(62470.5, cache.quotes("bitcoin", false, QUOTE_DAY, QUOTE_DAY).get(QUOTE_DAY), 0);
            var legacy=cache.observations(null,0).get(0);
            assertEquals(SAVED_AT,legacy.at);
            assertEquals(10400,legacy.totalValue,0);
            assertNull(legacy.composition);
        }
    }

    private SharedPreferences settings() {
        return context.getSharedPreferences("MainActivity", Context.MODE_PRIVATE);
    }

    private void checkVersion(String name, long code) throws Exception {
        android.content.pm.PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
        assertEquals(name, info.versionName);
        assertEquals(code, info.getLongVersionCode());
    }

    private void verifyLocalPurchase(boolean seed) throws Exception {
        FirebaseOptions options = new FirebaseOptions.Builder().setProjectId("demo-coinfolio-upgrade-210")
                .setApplicationId("1:123456:android:abc").setApiKey("test-only").build();
        FirebaseApp app = FirebaseApp.initializeApp(context, options, UID);
        FirebaseFirestore db = FirebaseFirestore.getInstance(app);
        db.useEmulator("127.0.0.1", 8080);
        try {
            Tasks.await(db.disableNetwork(), 10, TimeUnit.SECONDS);
            DocumentReference purchase = db.collection("users").document(UID).collection("purchases").document("test-buy");
            if (seed) {
                Map<String, Object> fields = new HashMap<>();
                fields.put("coin", "bitcoin");
                fields.put("date", "2026-01-10");
                fields.put("quantity", .25);
                fields.put("price", 40000.0);
                fields.put("invested", 10100.0);
                purchase.set(fields);
            }
            DocumentSnapshot local = Tasks.await(purchase.get(Source.CACHE), 10, TimeUnit.SECONDS);
            assertTrue(local.exists());
            assertEquals(.25, local.getDouble("quantity"), 0);
            assertEquals(10100, local.getDouble("invested"), 0);
        } finally {
            Tasks.await(db.terminate(), 10, TimeUnit.SECONDS);
            app.delete();
        }
    }
}
