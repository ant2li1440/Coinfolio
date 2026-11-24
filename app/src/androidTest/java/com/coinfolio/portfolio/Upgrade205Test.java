package com.coinfolio.portfolio;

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

public final class Upgrade205Test {
    private static final String UID = "ci-aurora-upgrade-204-205";
    private static final long QUOTE_DAY = LocalDate.of(2021, 10, 30).toEpochDay() * 86400;
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test public void writeOnBaseline() throws Exception {
        checkVersion("2.0.4", 17);
        LocalBackups backups = new LocalBackups(context, UID);
        Portfolio.Purchase purchase = new Portfolio.Purchase("test-buy", "bitcoin", .25, 40000, "2026-01-10", 10100);
        Portfolio.BalanceOperation fee = new Portfolio.BalanceOperation("test-fee", "bitcoin", "fee", -.01, "2026-01-11", "");
        backups.stageIfChanged(new BackupJson(Collections.singletonList(purchase),
                Collections.emptyList(), Collections.singletonList(fee)));
        backups.archive();
        assertTrue(new BalanceHistoryStore(context, UID)
                .append(new BalanceHistory.Record(1770000000000L, 10400, 10100)).success);
        try (HistoryQuoteStore cache = new HistoryQuoteStore(context, backups.account)) {
            cache.save(new AutomaticHistory.Page("bitcoin", false, AutomaticHistory.COINBASE, QUOTE_DAY, QUOTE_DAY),
                    Collections.singletonMap(QUOTE_DAY, 62470.5), 0);
        }
        AuroraTheme.setMode(context, "dark");
        assertTrue(settings().edit().putBoolean("autoMarketPrices", false).putInt("priceMinutes", 30).commit());
        verifyLocalPurchase(true);
    }

    @Test public void readAfterUpdate() throws Exception {
        checkVersion("2.0.5", 18);
        assertEquals("dark", AuroraTheme.getMode(context));
        assertFalse(settings().getBoolean("autoMarketPrices", true));
        assertEquals(30, settings().getInt("priceMinutes", 0));
        verifyLocalPurchase(false);
        LocalBackups backups = new LocalBackups(context, UID);
        assertEquals(1, backups.versions().length);
        backups.verify(backups.versions()[0]);
        BackupJson saved = BackupJson.decode(new String(Files.readAllBytes(backups.versions()[0].toPath()), StandardCharsets.UTF_8));
        assertEquals("test-buy", saved.purchases.get(0).id);
        assertEquals(10100, saved.purchases.get(0).invested, 0);
        assertEquals("test-fee", saved.operations.get(0).id);
        assertEquals(.24, Portfolio.holdings(saved.purchases, saved.operations).get(0).quantity, 1e-12);
        assertEquals(10400, new BalanceHistoryStore(context, UID).load().records.get(0).totalValue, 0);
        try (HistoryQuoteStore cache = new HistoryQuoteStore(context, backups.account)) {
            assertEquals(62470.5, cache.quotes("bitcoin", false, QUOTE_DAY, QUOTE_DAY).get(QUOTE_DAY), 0);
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
        FirebaseOptions options = new FirebaseOptions.Builder().setProjectId("demo-coinfolio-upgrade-205")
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
