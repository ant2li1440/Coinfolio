package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.*;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import android.app.Dialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Verifies the current APK only. The shared benchmark class also runs against 2.0.3. */
@RunWith(AndroidJUnit4.class)
public final class AutomaticHistoryAndroidTest extends AuroraScreenshotTest {
    @Test public void automaticChartsPersistAcrossReopening() throws Exception {
        Context context=instrumentation.getTargetContext();
        java.util.concurrent.atomic.AtomicInteger calls=new java.util.concurrent.atomic.AtomicInteger();
        var quoteWindow=new java.util.concurrent.atomic.AtomicLong(
                java.time.Instant.parse("2026-11-25T13:45:00Z").toEpochMilli());
        String account=new LocalBackups(context,FIXTURE_UID).account;
        int recordedRequests=0;
        for(int launch=0;launch<2;launch++){
            final boolean second=launch==1;
            activity=(MainActivity)instrumentation.startActivitySync(new Intent(context,MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            instrumentation.waitForIdleSync();
            try {
                onMain(this::seedInMemoryFixture);
                onMain(()->{
                    quotesModel().setAuto(false);
                    set("chartClock",(java.util.function.LongSupplier)quoteWindow::get);
                    set("dailyHistory",java.util.Collections.emptyMap());
                    set("historyGatewayOverride",(AutomaticHistory.Gateway)page->{
                        calls.incrementAndGet();
                        Map<Long,Double> quotes=new java.util.LinkedHashMap<>();
                        for(long at=page.from;at<=page.through;at+=page.step)
                            quotes.put(at,page.coin.equals("bitcoin")?68100.0:3130.0);
                        return quotes;
                    });
                    click(v->description(v).equals("Аналитика"));
                });
                awaitAutomaticChart();
                if(!second)assertTrue("Fresh cache started the provider automatically",calls.get()>0);
                int before=calls.get();
                onMain(()->{
                    click(v->description(v).equals("Портфель"));
                    click(v->description(v).equals("Аналитика"));
                });
                SystemClock.sleep(300);
                assertEquals("Reopening reuses stored history",before,calls.get());
                if (!second) recordedRequests=before;
                else {
                    assertEquals("A recreated Activity reads disk and needs no new quote",recordedRequests,calls.get());
                    quoteWindow.addAndGet(3_600_000L);
                    onMain(()->{
                        click(v->description(v).equals("Портфель"));
                        click(v->description(v).equals("Аналитика"));
                    });
                    awaitAutomaticChart();
                    assertEquals("Only one new hourly candle is requested for each asset",recordedRequests+5,calls.get());
                }
            }finally{onMain(()->activity.finish());instrumentation.waitForIdleSync();}
        }
        try(HistoryQuoteStore cache=new HistoryQuoteStore(context,account)){
            assertFalse(cache.quotes("bitcoin",false,0,Long.MAX_VALUE).isEmpty());
        }
    }

    private void awaitAutomaticChart() throws Exception {
        long end=SystemClock.elapsedRealtime()+45_000;
        java.util.concurrent.atomic.AtomicBoolean finished=new java.util.concurrent.atomic.AtomicBoolean();
        while(!finished.get() && SystemClock.elapsedRealtime()<end){
            onMain(()->{
                View root=activity.getWindow().getDecorView();
                finished.set(get("downloadedHistoryKey")!=null && get("historyDownload")==null
                        && findView(root,v->v instanceof PerformanceChartView)!=null);
            });
            if(!finished.get())SystemClock.sleep(75);
        }
        assertTrue("Automatic chart completed",finished.get());
    }

}
