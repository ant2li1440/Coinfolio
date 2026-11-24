package com.coinfolio.portfolio;

import static org.junit.Assert.*;

import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.firestore.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

/** Both halves run on one offline emulator with the same app data directory. */
public final class Upgrade202Test {
    private final Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final String account="ci-upgrade-201-202";
    private void checkStoredPurchase(boolean seed) throws Exception {
        FirebaseOptions options=new FirebaseOptions.Builder().setProjectId("demo-coinfolio-upgrade")
                .setApplicationId("1:123456:android:abc").setApiKey("test-only").build();
        FirebaseApp app=FirebaseApp.initializeApp(context,options,account);
        FirebaseFirestore db=FirebaseFirestore.getInstance(app);
        db.useEmulator("127.0.0.1",8080);
        try{
            Tasks.await(db.disableNetwork(),10,TimeUnit.SECONDS);
            DocumentReference purchase=db.collection("users").document(account).collection("purchases").document("buy-1");
            if(seed){
                Map<String,Object> values=new HashMap<>();
                values.put("coin","bitcoin");values.put("date","2025-04-05");values.put("quantity",.125);
                values.put("price",32000.0);values.put("invested",4010.0);
                purchase.set(values);
            }
            DocumentSnapshot stored=Tasks.await(purchase.get(Source.CACHE),10,TimeUnit.SECONDS);
            assertTrue(stored.exists());
            assertEquals(.125,stored.getDouble("quantity"),0);
            assertEquals(4010,stored.getDouble("invested"),0);
        }finally{Tasks.await(db.terminate(),10,TimeUnit.SECONDS);app.delete();}
    }
    @Test public void seedOn201() throws Exception {
        assertEquals("2.0.1",context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName);
        checkStoredPurchase(true);
        assertTrue(new BalanceHistoryStore(context,account).append(new BalanceHistory.Record(1770000000000L,4050,4010)).success);
    }
    @Test public void verifyOn202() throws Exception {
        assertEquals("2.0.2",context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName);
        checkStoredPurchase(false);
        List<BalanceHistory.Record> records=new BalanceHistoryStore(context,account).load().records;
        assertEquals(1,records.size());
        assertEquals(4050,records.get(0).totalValue,0);
    }
}
