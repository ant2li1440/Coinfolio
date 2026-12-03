package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.*;

import com.coinfolio.portfolio.domain.*;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.work.*;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.*;
import com.google.firebase.auth.*;
import com.google.firebase.firestore.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class ArchiveRestoreTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test public void roundTripAndRepeatedOfflineImport() throws Exception {
        String uid = "fixture-" + UUID.randomUUID();
        LocalBackups store = new LocalBackups(context, uid);
        assertFalse(store.hasFolder());
        Portfolio.Purchase purchase = new Portfolio.Purchase("buy-1","bitcoin",.02,30000,"2024-02-04",605);
        Portfolio.BalanceOperation fee = new Portfolio.BalanceOperation("fee-1","bitcoin","fee",-.001,"2024-02-05","fee");
        BackupJson snapshot = new BackupJson(Arrays.asList(purchase), Arrays.asList(Portfolio.asset("bitcoin")), Arrays.asList(fee));
        assertTrue(store.stageIfChanged(snapshot));
        assertFalse(store.stageIfChanged(snapshot));
        WorkManager manager = WorkManager.getInstance(context);
        OneTimeWorkRequest work = new OneTimeWorkRequest.Builder(LocalBackups.ArchiveWorker.class)
                .setInputData(new Data.Builder().putString("account",store.account).build()).build();
        manager.enqueue(work).getResult().get(10, TimeUnit.SECONDS);
        long end = android.os.SystemClock.elapsedRealtime() + 20000;
        while (android.os.SystemClock.elapsedRealtime() < end &&
                !manager.getWorkInfoById(work.getId()).get().getState().isFinished()) Thread.sleep(100);
        assertEquals(WorkInfo.State.SUCCEEDED, manager.getWorkInfoById(work.getId()).get().getState());
        File file = store.archive();
        assertEquals(1,store.versions().length);
        store.verify(file);
        BackupJson decoded = BackupJson.decode(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        assertEquals(605, decoded.purchases.get(0).invested, 0);
        assertEquals(.019, Portfolio.holdings(decoded.purchases, decoded.operations).get(0).quantity, 1e-12);
        assertEquals("BTC", decoded.assets.get(0).symbol);

        FirebaseOptions options = new FirebaseOptions.Builder().setApplicationId("1:123456:android:abc")
                .setApiKey("test-only").setProjectId("demo-coinfolio-offline").build();
        FirebaseApp app = FirebaseApp.initializeApp(context, options, uid);
        FirebaseFirestore db = FirebaseFirestore.getInstance(app);
        db.useEmulator("127.0.0.1", 8080);
        Tasks.await(db.disableNetwork(), 10, TimeUnit.SECONDS);
        FirebaseAuth auth = mock(FirebaseAuth.class);
        FirebaseUser user = mock(FirebaseUser.class);
        when(user.getUid()).thenReturn(uid);
        when(auth.getCurrentUser()).thenReturn(user);
        try {
            CloudRepository repository = new CloudRepository(uid, auth, db);
            for (int i = 0; i < 2; i++) {
                repository.importPortfolio(decoded.purchases, decoded.assets, decoded.operations, null);
                QuerySnapshot rows = Tasks.await(db.collection("users").document(uid).collection("purchases")
                        .get(Source.CACHE), 10, TimeUnit.SECONDS);
                assertEquals(1, rows.size());
                assertEquals("buy-1", rows.getDocuments().get(0).getId());
                assertEquals(605, rows.getDocuments().get(0).getDouble("invested"), 0);
            }
        } finally { Tasks.await(db.terminate(), 10, TimeUnit.SECONDS); app.delete(); }

        Portfolio.Purchase edited = new Portfolio.Purchase("buy-1","bitcoin",.02,30000,"2024-02-04",607);
        store.stagePurchase(edited, edited.id, snapshot);
        File changed = awaitVersion(store, 2);
        BackupJson updated = BackupJson.decode(new String(Files.readAllBytes(changed.toPath()), StandardCharsets.UTF_8));
        assertEquals(1, updated.purchases.size());
        assertEquals(607, updated.purchases.get(0).invested, 0);
        store.stagePurchase(null, edited.id, snapshot);
        File second = awaitVersion(store, 3);
        BackupJson deleted = BackupJson.decode(new String(Files.readAllBytes(second.toPath()), StandardCharsets.UTF_8));
        assertTrue(deleted.purchases.isEmpty());
        store.verify(file);
        Files.write(second.toPath(), "{}".getBytes(StandardCharsets.UTF_8));
        try { store.verify(second); fail("Corrupt archive accepted"); } catch (IOException expected) {}
        assertEquals(0, new LocalBackups(context, uid + "-other").versions().length);
    }

    @Test public void earlierArchivesKeepStablePurchaseIdsAndActualCost() throws Exception {
        for(int version=1;version<=2;version++) {
            org.json.JSONObject row=new org.json.JSONObject().put("coin","bitcoin").put("quantity",.02)
                    .put("price",30000).put("dateISO","2024-02-04");
            org.json.JSONObject raw=new org.json.JSONObject().put("version",version)
                    .put("purchases",new org.json.JSONArray().put(row));
            if(version==2){row.put("invested",606);raw.put("assets",new org.json.JSONArray());}
            String json=raw.toString();
            BackupJson first=BackupJson.decode(json);
            assertEquals(first.purchases.get(0).id,BackupJson.decode(json).purchases.get(0).id);
            BackupJson exported=BackupJson.decode(first.encode("").toString());
            assertEquals(version==1?600:606,exported.purchases.get(0).invested,0);
            assertEquals(.02,Portfolio.holdings(exported.purchases,exported.operations).get(0).quantity,0);
        }
    }

    private File awaitVersion(LocalBackups store, int count) throws Exception {
        long until = android.os.SystemClock.elapsedRealtime() + 30000;
        while (store.versions().length < count && android.os.SystemClock.elapsedRealtime() < until)
            Thread.sleep(150);
        File[] versions = store.versions();
        assertEquals(count, versions.length);
        return versions[0];
    }
}
